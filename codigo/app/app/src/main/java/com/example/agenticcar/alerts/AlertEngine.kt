package com.example.agenticcar.alerts

import com.example.agenticcar.data.EngineSetup
import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.data.recording.SteadyClock
import com.example.agenticcar.protocol.obd.PidCatalog

enum class AlertLevel { ATTENTION, CRITICAL }

enum class AlertKind {
    OVERHEAT,
    CHARGING_LOW,
    CHARGING_HIGH,
    BATTERY_LOW,

    /** Engine running but no coolant reading: the overheating alarm is blind. */
    COOLANT_LOST,

    /** Engine running but the voltage stopped arriving: the charging alarm is blind. */
    VOLTAGE_LOST,

    /** The link dropped with the engine running, or the car moves with nothing watching it. */
    CONNECTION_LOST,
}

/**
 * Alarm levels. The defaults are starting points gathered for this project, not factory
 * specifications. The first coolant level sits above the 106 °C at which the service manual says the
 * electric fan may only start, so that ordinary traffic stays silent.
 */
data class AlertThresholds(
    val coolantAttentionC: Double = 110.0,
    val coolantCriticalC: Double = 115.0,
    val chargingLowV: Double = 13.0,
    val chargingHighV: Double = 15.2,
    val batteryLowV: Double = 12.0,
) {
    val valid: Boolean
        get() = coolantAttentionC in 80.0..130.0 && coolantCriticalC in 80.0..130.0 &&
            coolantAttentionC < coolantCriticalC &&
            batteryLowV in 9.0..13.0 && chargingLowV in 11.0..14.0 && chargingHighV in 14.0..17.0 &&
            batteryLowV < chargingLowV

    companion object {
        /**
         * A boosted engine has less margin, so its alarm comes earlier: a choice of this project, not a
         * specification. It still sits above the 106 °C at which the fan may only start.
         */
        fun defaultFor(setup: EngineSetup) =
            if (setup == EngineSetup.TURBO) AlertThresholds(coolantAttentionC = 108.0, coolantCriticalC = 112.0) else AlertThresholds()
    }
}

data class ActiveAlert(
    val kind: AlertKind,
    val level: AlertLevel,
    val value: Double?,
    val since: Long,
    /** [value] is the last one read, not the present one. */
    val stale: Boolean = false,
)

/** Whether the water is being watched right now, and how old its last reading is. */
data class WatchStatus(
    val connected: Boolean = false,
    val watching: Boolean = false,
    /** Null until the first reading. It keeps growing after the connection is lost. */
    val ageMs: Long? = null,
)

/**
 * Decides which alarms are active. Pure and clock-free, so every rule is unit-tested.
 *
 * - Overheating needs two consecutive hot readings and clears [COOLANT_HYSTERESIS_C] below the level.
 * - Charging voltage is judged only after the engine has run for [CHARGING_SETTLE_MS], and must stay
 *   out of range for a while: cranking and idle dips are normal.
 * - Missing data is an alarm too. Silence must never be mistaken for "all is well".
 * - A silenced overheating alarm sounds again when the water rises [RISE_AFTER_SILENCE_C] more.
 * - An overheating alarm survives the loss of the link: only a new reading or the driver ends it.
 */
class AlertEngine(var thresholds: AlertThresholds = AlertThresholds()) {

    /** A condition that must hold for [holdMs] before it counts. */
    private class Sustained(private val holdMs: Long) {
        private var since: Long? = null
        fun update(bad: Boolean, t: Long): Boolean {
            if (!bad) {
                since = null
                return false
            }
            val start = since ?: t.also { since = it }
            return t - start >= holdMs
        }
        fun reset() {
            since = null
        }
    }

    private class Mute(val level: AlertLevel, val until: Long, val value: Double?)

    private val clock = SteadyClock()
    private var connectedAt: Long? = null
    private var coolant: Double? = null
    private var coolantAt: Long? = null

    /** Like [coolantAt], but it survives the loss of the link, to tell how long nothing has been seen. */
    private var coolantSeenAt: Long? = null
    private var hotReadings = 0
    private var criticalReadings = 0
    private var volts: Double? = null
    private var rpm = 0.0
    private var rpmAt: Long? = null
    private var speed = 0.0
    private var runningSince: Long? = null
    private var stoppedSince: Long? = null
    private var movingSince: Long? = null
    private var voltsAt: Long? = null
    private var linkLostAt: Long? = null

    /** The overheating alarm that was active when the link was lost. */
    private var held: ActiveAlert? = null

    /** A session ended without the user asking for it, and nothing replaced it yet. */
    private var unwatched = false
    private var gpsMovingSince: Long? = null

    private val chargingLow = Sustained(CHARGING_LOW_HOLD_MS)
    private val chargingVeryLow = Sustained(CHARGING_VERY_LOW_HOLD_MS)
    private val chargingHigh = Sustained(CHARGING_HIGH_HOLD_MS)
    private val batteryLow = Sustained(BATTERY_LOW_HOLD_MS)

    private val alerts = LinkedHashMap<AlertKind, ActiveAlert>()
    private val mutes = HashMap<AlertKind, Mute>()

    /** Most severe first. */
    val active: List<ActiveAlert>
        get() = alerts.values.sortedWith(compareByDescending<ActiveAlert> { it.level }.thenBy { it.kind })

    fun onConnected(t: Long) {
        forgetReadings()
        connectedAt = clock.at(t)
        linkLostAt = null
        unwatched = false
        gpsMovingSince = null
        evaluate(clock.at(t))
    }

    /**
     * The session ended without the user asking for it. [carSilent] tells the two causes apart: the reader
     * still answers but the car does not, which at a standstill is just the ignition being switched off.
     * A reader that disappears with the engine running is always worth an alarm.
     */
    fun onLinkLost(t: Long, carSilent: Boolean = false) {
        if (connectedAt == null) return
        val moving = speed > MOVING_KMH
        val watching = moving || runningSince != null
        alerts[AlertKind.OVERHEAT]?.let { held = it.copy(stale = true) }
        forgetReadings()
        connectedAt = null
        unwatched = true
        if (if (carSilent) moving else watching) linkLostAt = clock.at(t)
        evaluate(clock.at(t))
    }

    /** The user ended the session: nothing is being watched, nothing may sound. */
    fun reset() {
        forgetReadings()
        connectedAt = null
        linkLostAt = null
        unwatched = false
        gpsMovingSince = null
        coolantSeenAt = null
        held = null
        alerts.clear()
        mutes.clear()
        clock.reset()
    }

    fun onReadings(time: Long, readings: List<Reading>) {
        val t = clock.at(time)
        for (r in readings) {
            when (r.signalId) {
                PidCatalog.ID_COOLANT -> onCoolant(t, r.value)
                PidCatalog.ADAPTER_VOLTAGE_ID -> {
                    volts = r.value
                    voltsAt = t
                }
                PidCatalog.ID_SPEED -> {
                    speed = r.value
                    movingSince = if (speed > MOVING_KMH) movingSince ?: t else null
                }
                PidCatalog.ID_GPS_SPEED -> gpsMovingSince = if (r.value > GPS_MOVING_KMH) gpsMovingSince ?: t else null
                PidCatalog.ID_RPM -> {
                    rpm = r.value
                    rpmAt = t
                    if (rpm > RUNNING_RPM) {
                        if (runningSince == null) runningSince = t
                        stoppedSince = null
                    } else {
                        runningSince = null
                        if (stoppedSince == null) stoppedSince = t
                    }
                }
            }
        }
        evaluate(t)
    }

    private fun onCoolant(t: Long, value: Double) {
        // The ends of the scale mean a broken sensor or wire, not a temperature.
        if (value !in COOLANT_BELIEVABLE_C) return
        // The first reading after a reconnection takes over from the alarm that was being held.
        held?.let {
            hotReadings = 1
            criticalReadings = if (it.level == AlertLevel.CRITICAL) 1 else 0
            held = null
        }
        coolant = value
        coolantAt = t
        coolantSeenAt = t
        hotReadings = if (value >= thresholds.coolantAttentionC) hotReadings + 1 else 0
        criticalReadings = if (value >= thresholds.coolantCriticalC) criticalReadings + 1 else 0
    }

    fun tick(t: Long) = evaluate(clock.at(t))

    /**
     * Silences what is active now for [SILENCE_MS]; a more severe level, or hotter water, still sounds. For an alarm held
     * from a lost connection this is the driver's confirmation, and it ends.
     */
    fun silence(t: Long) {
        val now = clock.at(t)
        if (held != null) {
            held = null
            alerts.remove(AlertKind.OVERHEAT)
        }
        for (a in alerts.values) mutes[a.kind] = Mute(a.level, now + SILENCE_MS, a.value)
    }

    /** The most severe alert that should be making noise, or null. */
    fun audible(t: Long): ActiveAlert? = active.firstOrNull { a ->
        val mute = mutes[a.kind]
        mute == null || clock.peek(t) >= mute.until || a.level > mute.level
    }

    fun watch(t: Long): WatchStatus {
        val age = coolantSeenAt?.let { (clock.peek(t) - it).coerceAtLeast(0) }
        return WatchStatus(
            connected = connectedAt != null,
            watching = connectedAt != null && coolantAt != null && age != null && age < FRESH_MS,
            ageMs = age,
        )
    }

    private fun evaluate(t: Long) {
        val kept = held
        if (kept != null) {
            set(AlertKind.OVERHEAT, kept.level, kept.value, t, stale = true)
        } else {
            set(AlertKind.OVERHEAT, overheatLevel(), coolant, t, stale = coolantAt?.let { t - it >= FRESH_MS } == true)
        }
        // The driver silenced a temperature, not whatever comes after it.
        val silencedAt = mutes[AlertKind.OVERHEAT]?.value
        val water = coolant
        if (silencedAt != null && water != null && water >= silencedAt + RISE_AFTER_SILENCE_C) mutes.remove(AlertKind.OVERHEAT)

        val voltsLost = voltsAt?.let { t - it >= VOLTAGE_LOST_MS } == true
        val v = volts.takeUnless { voltsLost }
        val settled = runningSince?.let { t - it >= CHARGING_SETTLE_MS } == true
        val veryLow = chargingVeryLow.update(settled && v != null && v < thresholds.batteryLowV, t)
        val low = chargingLow.update(settled && v != null && v < thresholds.chargingLowV, t)
        set(
            AlertKind.CHARGING_LOW,
            when {
                veryLow -> AlertLevel.CRITICAL
                low -> AlertLevel.ATTENTION
                else -> null
            },
            v, t,
        )
        val high = chargingHigh.update(settled && v != null && v > thresholds.chargingHighV, t)
        set(AlertKind.CHARGING_HIGH, if (high) AlertLevel.CRITICAL else null, v, t)

        val flat = batteryLow.update(stoppedSince != null && v != null && v < thresholds.batteryLowV, t)
        set(AlertKind.BATTERY_LOW, if (flat) AlertLevel.ATTENTION else null, v, t)

        // With the car stopped and nothing at all arriving, the ignition was most likely switched off:
        // the session is about to end by itself, and that is not worth an alarm.
        val talking = rpmAt?.let { t - it < FRESH_MS } == true
        // Speed counts as well: some cars or readers may never give the revs.
        val watchedSince = (runningSince ?: movingSince)?.let { maxOf(it, coolantAt ?: it) }
        val blind = connectedAt != null && watchedSince != null && t - watchedSince >= COOLANT_LOST_MS &&
            (talking || speed > MOVING_KMH)
        set(AlertKind.COOLANT_LOST, if (blind) AlertLevel.ATTENTION else null, null, t)

        val blindVolts = connectedAt != null && voltsLost && runningSince != null && (talking || speed > MOVING_KMH)
        set(AlertKind.VOLTAGE_LOST, if (blindVolts) AlertLevel.ATTENTION else null, null, t)

        // The car went quiet while parked, which looked like the end of the trip, and then drove off.
        if (unwatched && linkLostAt == null && gpsMovingSince?.let { t - it >= GPS_MOVING_MS } == true) linkLostAt = t
        set(AlertKind.CONNECTION_LOST, if (linkLostAt != null) AlertLevel.ATTENTION else null, null, t)
    }

    private fun overheatLevel(): AlertLevel? {
        val c = coolant ?: return null
        val current = alerts[AlertKind.OVERHEAT]?.level
        return when {
            criticalReadings >= CONFIRM_READINGS -> AlertLevel.CRITICAL
            current == AlertLevel.CRITICAL && c > thresholds.coolantCriticalC - COOLANT_HYSTERESIS_C -> AlertLevel.CRITICAL
            hotReadings >= CONFIRM_READINGS -> AlertLevel.ATTENTION
            current != null && c > thresholds.coolantAttentionC - COOLANT_HYSTERESIS_C -> AlertLevel.ATTENTION
            else -> null
        }
    }

    private fun set(kind: AlertKind, level: AlertLevel?, value: Double?, t: Long, stale: Boolean = false) {
        if (level == null) {
            alerts.remove(kind)
            // Coming back later is news: it must sound again.
            mutes.remove(kind)
            return
        }
        val old = alerts[kind]
        alerts[kind] = ActiveAlert(kind, level, value, if (old?.level == level) old.since else t, stale)
    }

    private fun forgetReadings() {
        coolant = null
        coolantAt = null
        hotReadings = 0
        criticalReadings = 0
        volts = null
        voltsAt = null
        movingSince = null
        rpm = 0.0
        rpmAt = null
        speed = 0.0
        runningSince = null
        stoppedSince = null
        listOf(chargingLow, chargingVeryLow, chargingHigh, batteryLow).forEach { it.reset() }
    }

    companion object {
        const val SILENCE_MS = 5 * 60_000L
        const val COOLANT_HYSTERESIS_C = 3.0
        const val RISE_AFTER_SILENCE_C = 3.0
        const val COOLANT_LOST_MS = 20_000L
        const val VOLTAGE_LOST_MS = 60_000L
        const val FRESH_MS = 10_000L
        const val GPS_MOVING_MS = 60_000L
        const val CHARGING_SETTLE_MS = 30_000L
        const val CHARGING_LOW_HOLD_MS = 20_000L
        const val CHARGING_VERY_LOW_HOLD_MS = 10_000L
        const val CHARGING_HIGH_HOLD_MS = 5_000L
        const val BATTERY_LOW_HOLD_MS = 30_000L
        private const val CONFIRM_READINGS = 2
        private const val RUNNING_RPM = 400.0
        private const val MOVING_KMH = 5.0
        private const val GPS_MOVING_KMH = 15.0
        private val COOLANT_BELIEVABLE_C = -39.0..150.0
    }
}

package com.example.agenticcar.alerts

import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.protocol.obd.PidCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertEngineTest {

    private val engine = AlertEngine().apply { onConnected(0) }
    private var now = 0L

    /** One reading of everything per second. */
    private fun drive(seconds: Int, coolant: Double? = 98.0, volts: Double = 14.1, rpm: Double = 1_600.0, speed: Double = 50.0) = repeat(seconds) {
        now += 1_000
        engine.onReadings(
            now,
            listOfNotNull(
                Reading(PidCatalog.ID_RPM, rpm), Reading(PidCatalog.ID_SPEED, speed), Reading(PidCatalog.ADAPTER_VOLTAGE_ID, volts),
                coolant?.let { Reading(PidCatalog.ID_COOLANT, it) },
            ),
        )
    }

    private fun level(kind: AlertKind) = engine.active.firstOrNull { it.kind == kind }?.level

    @Test
    fun healthyDrive_isSilent() {
        drive(600)
        assertTrue(engine.active.isEmpty())
        assertNull(engine.audible(now))
    }

    @Test
    fun overheat_needsTwoReadingsAndEscalates() {
        drive(60)
        drive(1, coolant = 110.0)
        assertNull(level(AlertKind.OVERHEAT))
        drive(1, coolant = 110.0)
        assertEquals(AlertLevel.ATTENTION, level(AlertKind.OVERHEAT))
        drive(2, coolant = 115.0)
        assertEquals(AlertLevel.CRITICAL, level(AlertKind.OVERHEAT))
    }

    @Test
    fun overheat_clearsOnlyWellBelowTheLevel() {
        drive(2, coolant = 111.0)
        drive(1, coolant = 108.0)
        assertEquals(AlertLevel.ATTENTION, level(AlertKind.OVERHEAT))
        drive(1, coolant = 107.0)
        assertNull(level(AlertKind.OVERHEAT))
    }

    /** The electric fan may only start at 106 °C: traffic on a hot day must stay silent. */
    @Test
    fun normalFanCycle_isSilent() {
        drive(60)
        drive(120, coolant = 108.0, speed = 0.0, rpm = 750.0)
        assertTrue(engine.active.isEmpty())
    }

    @Test
    fun silence_lastsFiveMinutesButNotAgainstAWorseLevel() {
        drive(2, coolant = 111.0)
        engine.silence(now)
        assertNull(engine.audible(now))
        assertNotNull(engine.audible(now + AlertEngine.SILENCE_MS))
        drive(2, coolant = 116.0)
        assertEquals(AlertLevel.CRITICAL, engine.audible(now)?.level)
    }

    @Test
    fun alarmThatComesBack_soundsAgainDespiteTheSilence() {
        drive(2, coolant = 111.0)
        engine.silence(now)
        drive(2, coolant = 95.0)
        drive(2, coolant = 111.0)
        assertNotNull(engine.audible(now))
    }

    @Test
    fun charging_ignoresTheFirstSecondsAndShortDips() {
        drive(29, volts = 12.4)
        assertNull(level(AlertKind.CHARGING_LOW))
        drive(30)
        drive(15, volts = 12.5)
        drive(5)
        assertNull(level(AlertKind.CHARGING_LOW))
        drive(25, volts = 12.5)
        assertEquals(AlertLevel.ATTENTION, level(AlertKind.CHARGING_LOW))
        drive(15, volts = 11.8)
        assertEquals(AlertLevel.CRITICAL, level(AlertKind.CHARGING_LOW))
    }

    @Test
    fun overcharging_isCritical() {
        drive(40)
        drive(7, volts = 15.8)
        assertEquals(AlertLevel.CRITICAL, level(AlertKind.CHARGING_HIGH))
    }

    @Test
    fun batteryWithEngineOff_isJudgedApart() {
        drive(20, volts = 12.4, rpm = 0.0, speed = 0.0)
        assertTrue(engine.active.isEmpty())
        drive(35, volts = 11.7, rpm = 0.0, speed = 0.0)
        assertEquals(AlertLevel.ATTENTION, level(AlertKind.BATTERY_LOW))
        assertNull(level(AlertKind.CHARGING_LOW))
    }

    @Test
    fun missingCoolantReading_isAnAlarm() {
        drive(30)
        drive(25, coolant = null)
        assertEquals(AlertLevel.ATTENTION, level(AlertKind.COOLANT_LOST))
        drive(1)
        assertNull(level(AlertKind.COOLANT_LOST))
    }

    @Test
    fun carGoingQuiet_soundsOnlyWhenMoving() {
        drive(30, speed = 0.0, rpm = 750.0)
        engine.onLinkLost(now, carSilent = true)
        assertTrue("ignition switched off", engine.active.isEmpty())

        engine.onConnected(now)
        drive(30)
        engine.onLinkLost(now, carSilent = true)
        assertEquals(AlertLevel.ATTENTION, level(AlertKind.CONNECTION_LOST))
        engine.onConnected(now)
        assertTrue(engine.active.isEmpty())
    }

    @Test
    fun readerDroppingAtTheLights_isAnAlarm_butNotWithTheEngineOff() {
        drive(30, speed = 0.0, rpm = 750.0)
        engine.onLinkLost(now)
        assertEquals(AlertLevel.ATTENTION, level(AlertKind.CONNECTION_LOST))

        engine.onConnected(now)
        drive(30, speed = 0.0, rpm = 0.0, volts = 12.6)
        engine.onLinkLost(now)
        assertTrue(engine.active.isEmpty())
    }

    @Test
    fun carThatWentQuietParked_andThenDrivesOff_isAnAlarm() {
        fun gps(seconds: Int, kmh: Double) = repeat(seconds) {
            now += 1_000
            engine.onReadings(now, listOf(Reading(PidCatalog.ID_GPS_SPEED, kmh)))
        }
        drive(30, speed = 0.0, rpm = 750.0)
        engine.onLinkLost(now, carSilent = true)
        gps(600, 4.0)
        assertTrue("walking away", engine.active.isEmpty())
        gps(50, 40.0)
        assertTrue(engine.active.isEmpty())
        gps(15, 40.0)
        assertEquals(AlertLevel.ATTENTION, level(AlertKind.CONNECTION_LOST))
        engine.reset()
        gps(120, 40.0)
        assertTrue("the user disconnected", engine.active.isEmpty())
    }

    @Test
    fun overheatSurvivesTheLostLink_untilANewReadingOrTheDriver() {
        drive(30, speed = 0.0, rpm = 750.0)
        drive(3, coolant = 118.0, speed = 0.0, rpm = 750.0)
        engine.onLinkLost(now, carSilent = true)
        val kept = engine.audible(now)
        assertEquals(AlertKind.OVERHEAT, kept?.kind)
        assertEquals(118.0, kept!!.value!!, 0.0)
        assertTrue(kept.stale)

        engine.onConnected(now)
        assertEquals("reconnecting is not a reading", AlertLevel.CRITICAL, engine.audible(now)?.level)
        drive(1, coolant = 118.0)
        assertEquals(AlertLevel.CRITICAL, engine.audible(now)?.level)
        assertFalse(engine.audible(now)!!.stale)
        drive(1, coolant = 95.0)
        assertTrue(engine.active.isEmpty())

        drive(3, coolant = 118.0)
        engine.onLinkLost(now)
        engine.silence(now)
        assertNull(engine.audible(now))
        assertNull("confirmed by the driver", level(AlertKind.OVERHEAT))
        assertNotNull("but still without a connection", engine.audible(now + AlertEngine.SILENCE_MS))
    }

    @Test
    fun ignitionSwitchedOff_isNotAnAlarm() {
        drive(60, speed = 0.0, rpm = 750.0)
        for (s in 1..120) engine.tick(now + s * 1_000)
        assertTrue("${engine.active}", engine.active.isEmpty())
    }

    @Test
    fun reset_forgetsEverything() {
        drive(2, coolant = 120.0)
        engine.reset()
        engine.tick(now + 60_000)
        assertTrue(engine.active.isEmpty())
    }

    @Test
    fun thresholds_mustBeOrdered() {
        assertTrue(AlertThresholds().valid)
        assertFalse(AlertThresholds(coolantAttentionC = 116.0).valid)
        assertFalse(AlertThresholds(chargingLowV = 11.5).valid)
    }

    @Test
    fun silencedWater_soundsAgainOnlyThreeDegreesHotter() {
        val e = AlertEngine()
        e.onConnected(0)
        fun water(t: Long, c: Double) = e.onReadings(t, listOf(Reading(PidCatalog.ID_COOLANT, c)))
        water(1_000, 116.0)
        water(2_000, 116.0)
        e.silence(2_500)
        water(3_000, 118.0)
        assertNull(e.audible(3_000))
        water(4_000, 119.0)
        assertEquals(AlertKind.OVERHEAT, e.audible(4_000)?.kind)
        e.silence(4_500)
        water(5_000, 121.0)
        assertNull("counts from the last silence", e.audible(5_000))
        water(6_000, 122.0)
        assertNotNull(e.audible(6_000))
    }

    @Test
    fun watchStatus_tellsAnOldReadingFromAFreshOne() {
        val e = AlertEngine()
        assertEquals(WatchStatus(), e.watch(0))
        e.onConnected(0)
        assertEquals(WatchStatus(connected = true), e.watch(500))
        e.onReadings(1_000, listOf(Reading(PidCatalog.ID_COOLANT, 90.0)))
        assertEquals(WatchStatus(true, true, 2_000), e.watch(3_000))
        assertEquals(WatchStatus(true, false, 12_000), e.watch(13_000))
        e.onReadings(14_000, listOf(Reading(PidCatalog.ID_COOLANT, 90.0)))
        e.onLinkLost(15_000)
        assertEquals("the age goes on after the link is lost", WatchStatus(false, false, 6_000), e.watch(20_000))
        e.onConnected(21_000)
        assertFalse("a reading from before is not watching", e.watch(21_000).watching)
        e.reset()
        assertEquals(WatchStatus(), e.watch(22_000))
    }
}

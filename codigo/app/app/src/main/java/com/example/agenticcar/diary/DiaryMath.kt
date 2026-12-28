package com.example.agenticcar.diary

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** One visit to the pump. [full] means the tank was filled to the top. */
data class Fill(val t: Long, val km: Double, val litres: Double, val pricePerL: Double, val full: Boolean)

/** What the app recorded for one trip; [fuelL] is the uncorrected estimate. */
data class TripUse(val t: Long, val km: Double, val fuelL: Double?)

/** Consumption between two full tanks: the only measured figure, straight from the pump. */
data class TankInterval(val fromT: Long, val toT: Long, val km: Double, val litres: Double, val cost: Double) {
    val kmPerL: Double get() = km / litres
}

/** [factor] multiplies the app's fuel estimate so that it agrees with the pump. */
data class Calibration(val factor: Double, val recordedShare: Double)

object FuelMath {
    /** Trips must cover at least this share of the odometer distance to correct the estimate. */
    const val MIN_RECORDED_SHARE = 0.7
    private const val MAX_RECORDED_SHARE = 1.15
    private const val MIN_CALIBRATION_KM = 80.0
    private val FACTOR_RANGE = 0.4..2.5

    /**
     * Full-to-full intervals, oldest first. Partial fills in between add their litres; whatever
     * came before the first full tank is unknown and ignored.
     */
    fun intervals(fills: List<Fill>): List<TankInterval> {
        val out = ArrayList<TankInterval>()
        var start: Fill? = null
        var litres = 0.0
        var cost = 0.0
        for (f in fills.sortedWith(compareBy({ it.t }, { it.km }))) {
            litres += f.litres
            cost += f.litres * f.pricePerL
            if (!f.full) continue
            val from = start
            if (from != null && f.km > from.km && litres > 0) {
                out += TankInterval(from.t, f.t, f.km - from.km, litres, cost)
            }
            start = f
            litres = 0.0
            cost = 0.0
        }
        return out
    }

    /** From the latest interval with enough recorded driving, or null when the pump cannot be compared yet. */
    fun calibration(intervals: List<TankInterval>, trips: List<TripUse>): Calibration? {
        for (i in intervals.sortedByDescending { it.toT }) {
            if (i.km < MIN_CALIBRATION_KM) continue
            val inside = trips.filter { it.t >= i.fromT && it.t < i.toT && it.fuelL != null }
            val km = inside.sumOf { it.km }
            val fuel = inside.sumOf { it.fuelL ?: 0.0 }
            val share = km / i.km
            // Well above 1 means the odometer readings and the trips do not describe the same driving.
            if (share !in MIN_RECORDED_SHARE..MAX_RECORDED_SHARE || fuel <= 0) continue
            val factor = (i.litres / i.km) / (fuel / km)
            if (factor in FACTOR_RANGE) return Calibration(factor, share)
        }
        return null
    }

    /** The price of the fuel in the tank at [t]: the last fill before it, else the first one after. */
    fun priceAt(fills: List<Fill>, t: Long): Double? {
        val priced = fills.filter { it.pricePerL > 0 }.sortedBy { it.t }
        return (priced.lastOrNull { it.t <= t } ?: priced.firstOrNull())?.pricePerL
    }

    data class TripCost(val litres: Double, val kmPerL: Double?, val cost: Double?)

    fun tripCost(trip: TripUse, fills: List<Fill>, calibration: Calibration?): TripCost? {
        val litres = (trip.fuelL ?: return null) * (calibration?.factor ?: 1.0)
        return TripCost(
            litres = litres,
            kmPerL = if (trip.km >= 0.5 && litres > 0) trip.km / litres else null,
            cost = priceAt(fills, trip.t)?.let { it * litres },
        )
    }

    /** Last odometer reading plus the recorded distance since; a reminder, never a measurement. */
    fun estimateOdometer(readingT: Long, readingKm: Double, trips: List<TripUse>): Double =
        readingKm + trips.filter { it.t >= readingT }.sumOf { it.km }
}

enum class DueStatus { OVERDUE, SOON, OK, NEVER_DONE, NO_INTERVAL }

data class Due(
    val status: DueStatus,
    /** Negative once overdue. */
    val kmLeft: Double? = null,
    val daysLeft: Long? = null,
    val nextKm: Double? = null,
    val nextDate: LocalDate? = null,
)

object MaintenanceMath {
    private const val SOON_KM = 500.0
    private const val SOON_DAYS = 30L

    /** Whichever of distance and time comes first decides. */
    fun due(
        intervalKm: Int?,
        intervalMonths: Int?,
        lastKm: Double?,
        lastT: Long?,
        odometerKm: Double?,
        today: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Due {
        if (intervalKm == null && intervalMonths == null) return Due(DueStatus.NO_INTERVAL)
        if (lastKm == null || lastT == null) return Due(DueStatus.NEVER_DONE)
        val nextKm = intervalKm?.let { lastKm + it }
        val nextDate = intervalMonths?.let { Instant.ofEpochMilli(lastT).atZone(zone).toLocalDate().plusMonths(it.toLong()) }
        val kmLeft = if (nextKm != null && odometerKm != null) nextKm - odometerKm else null
        val daysLeft = nextDate?.let { ChronoUnit.DAYS.between(today, it) }
        val status = when {
            (kmLeft != null && kmLeft <= 0) || (daysLeft != null && daysLeft <= 0) -> DueStatus.OVERDUE
            (kmLeft != null && kmLeft <= SOON_KM) || (daysLeft != null && daysLeft <= SOON_DAYS) -> DueStatus.SOON
            else -> DueStatus.OK
        }
        return Due(status, kmLeft, daysLeft, nextKm, nextDate)
    }
}

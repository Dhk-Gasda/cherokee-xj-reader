package com.example.agenticcar.diary

import com.example.agenticcar.data.db.FuelingEntity
import com.example.agenticcar.data.db.MaintenanceItemEntity
import com.example.agenticcar.data.db.OdometerEntity
import com.example.agenticcar.data.db.ServiceEntity
import com.example.agenticcar.testTrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class DiaryTest {

    private val day = 86_400_000L
    private fun fill(d: Int, km: Double, litres: Double, price: Double = 6.0, full: Boolean = true) = Fill(d * day, km, litres, price, full)

    @Test
    fun intervals_measureFullToFullAndAddPartialFills() {
        val out = FuelMath.intervals(
            listOf(fill(1, 100_000.0, 60.0), fill(5, 100_200.0, 20.0, full = false), fill(9, 100_420.0, 40.0)),
        )
        assertEquals(1, out.size)
        assertEquals(420.0, out[0].km, 0.0)
        assertEquals(60.0, out[0].litres, 0.0)
        assertEquals(7.0, out[0].kmPerL, 1e-9)
        assertEquals(360.0, out[0].cost, 1e-9)
    }

    @Test
    fun intervals_needAFullTankAtBothEnds() {
        assertTrue(FuelMath.intervals(listOf(fill(1, 1_000.0, 20.0, full = false), fill(2, 1_200.0, 50.0))).isEmpty())
        assertTrue(FuelMath.intervals(listOf(fill(1, 1_000.0, 50.0), fill(2, 900.0, 50.0))).isEmpty())
    }

    @Test
    fun calibration_matchesThePumpAndCorrectsTheCost() {
        val fills = listOf(fill(1, 100_000.0, 60.0), fill(9, 100_400.0, 57.0))
        // The app saw 380 km and guessed 45 L, where the pump says 54.15 L for that distance.
        val trips = listOf(TripUse(3 * day, 200.0, 24.0), TripUse(6 * day, 180.0, 21.0))
        val c = FuelMath.calibration(FuelMath.intervals(fills), trips)!!
        assertEquals(1.2033, c.factor, 0.001)
        val cost = FuelMath.tripCost(trips[0], fills, c)!!
        assertEquals(24 * 1.2033, cost.litres, 0.05)
        assertEquals(cost.litres * 6.0, cost.cost!!, 1e-9)
    }

    @Test
    fun calibration_refusesPoorlyRecordedTanks() {
        val intervals = FuelMath.intervals(listOf(fill(1, 100_000.0, 60.0), fill(9, 100_400.0, 57.0)))
        assertNull(FuelMath.calibration(intervals, listOf(TripUse(3 * day, 150.0, 20.0))))
        assertNull(FuelMath.calibration(intervals, listOf(TripUse(3 * day, 600.0, 80.0))))
        assertNull(FuelMath.calibration(intervals, emptyList()))
    }

    @Test
    fun priceAt_usesTheFuelInTheTank() {
        val fills = listOf(fill(2, 1.0, 1.0, 5.5), fill(8, 2.0, 1.0, 6.5))
        assertEquals(5.5, FuelMath.priceAt(fills, day)!!, 0.0)
        assertEquals(5.5, FuelMath.priceAt(fills, 7 * day)!!, 0.0)
        assertEquals(6.5, FuelMath.priceAt(fills, 9 * day)!!, 0.0)
        assertNull(FuelMath.priceAt(emptyList(), day))
    }

    private fun due(km: Int?, months: Int?, odometer: Double?, today: String) =
        MaintenanceMath.due(km, months, 200_000.0, LocalDate.parse("2026-01-10").atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), odometer, LocalDate.parse(today), ZoneOffset.UTC)

    @Test
    fun due_whicheverComesFirst() {
        assertEquals(DueStatus.OK, due(5_000, 6, 202_000.0, "2026-03-01").status)
        assertEquals(DueStatus.SOON, due(5_000, 6, 204_600.0, "2026-03-01").status)
        assertEquals(DueStatus.OVERDUE, due(5_000, 6, 205_000.0, "2026-03-01").status)
        assertEquals(DueStatus.SOON, due(5_000, 6, 201_000.0, "2026-06-20").status)
        assertEquals(DueStatus.OVERDUE, due(null, 6, null, "2026-07-10").status)
        assertEquals(DueStatus.NO_INTERVAL, due(null, null, 1.0, "2026-03-01").status)
        assertEquals(DueStatus.NEVER_DONE, MaintenanceMath.due(5_000, null, null, null, 1.0, LocalDate.now()).status)
    }

    @Test
    fun build_joinsReadingsTripsAndServices() {
        val oil = MaintenanceItemEntity(1, "Óleo", 5_000, null)
        val tyres = MaintenanceItemEntity(2, "Pneus")
        val state = DiaryRepository.build(
            items = listOf(tyres, oil),
            services = listOf(ServiceEntity(1, 1, 2 * day, 200_000.0, "Óleo")),
            fuelings = listOf(FuelingEntity(1, 3 * day, 200_300.0, 50.0, 6.0, true)),
            readings = listOf(OdometerEntity(1, day, 199_000.0)),
            carTrips = listOf(testTrip(day, km = 999.0), testTrip(4 * day, km = 40.0, fuel = 6.0)),
            recentTrips = listOf(testTrip(4 * day, km = 40.0, fuel = 6.0), testTrip(5 * day, km = 3.0)),
            today = LocalDate.of(2026, 1, 1),
        )
        assertEquals(200_300.0, state.lastReading!!.km, 0.0)
        assertEquals(200_340.0, state.odometerKm!!, 0.0)
        assertEquals(listOf("Óleo", "Pneus"), state.items.map { it.item.name })
        assertEquals(4_660.0, state.items[0].due.kmLeft!!, 0.0)
        assertEquals(36.0, state.trips[0].cost!!.cost!!, 1e-9)
        assertNull(state.trips[1].cost)
    }

    @Test
    fun numbers_readTheWayPeopleTypeThem() {
        assertEquals(1234.5, parseDecimal("1.234,5")!!, 0.0)
        assertEquals(6.19, parseDecimal("6,19")!!, 0.0)
        assertEquals(5.999, parseDecimal("5.999")!!, 0.0)
        assertEquals(210_500.0, parseDecimal("210.500", grouped = true)!!, 0.0)
        assertEquals(210_500.0, parseDecimal("210500", grouped = true)!!, 0.0)
        for (bad in listOf("", "abc", "-5", "1,2,3", "NaN")) assertNull(bad, parseDecimal(bad))
    }

    @Test
    fun csv_usesCommasAndQuotes() {
        assertEquals("1,50", Csv.number(1.5, 2))
        assertEquals("", Csv.number(null, 2))
        assertEquals("a;\"b;c\";\"d\"\"e\"\n", Csv.row(listOf("a", "b;c", "d\"e")))
        assertNotNull(DiaryRepository.SUGGESTED_ITEMS)
    }
}

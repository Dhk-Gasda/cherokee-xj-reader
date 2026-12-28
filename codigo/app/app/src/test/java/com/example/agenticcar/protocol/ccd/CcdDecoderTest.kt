package com.example.agenticcar.protocol.ccd

import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.protocol.obd.PidCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CcdDecoderTest {
    private fun message(vararg b: Int) = b + (b.sum() and 0xFF)
    private fun values(vararg b: Int) = CcdDecoder.decode(message(*b)).associate { it.signalId to it.value }

    /** The figures on the screen of the video of a 1998 XJ: 864 rpm, 11.38 V and 61.0 psi. */
    @Test
    fun figuresFromTheVideo() {
        assertEquals(864.0, values(0xE4, 27, 90)[PidCatalog.ID_RPM]!!, 0.0)
        assertEquals(11.375, values(0xD4, 182, 230)[PidCatalog.ADAPTER_VOLTAGE_ID]!!, 0.0)
        assertEquals(61.0, values(0x0C, 91, 122, 160, 95)[CcdDecoder.ID_OIL_PRESSURE]!!, 0.0)
    }

    @Test
    fun temperaturesAndSpeed() {
        assertEquals(97.0, values(0x8C, 225, 158)[PidCatalog.ID_COOLANT]!!, 0.0)
        assertEquals(-10.0, values(0x8C, 118, 158)[PidCatalog.ID_COOLANT]!!, 0.0)
        assertEquals(80.0, values(0x24, 50, 80)[PidCatalog.ID_SPEED]!!, 0.0)
    }

    @Test
    fun damagedOrUnknownMessages_giveNothing() {
        // The document's own example of a good sum.
        assertTrue(CcdDecoder.sumMatches(intArrayOf(0xE4, 0x00, 0xF4, 0xD8)))
        assertEquals(emptyList<Reading>(), CcdDecoder.decode(intArrayOf(0xE4, 0x00, 0xF4, 0xD9)))
        assertEquals("wrong length", emptyList<Reading>(), CcdDecoder.decode(message(0xE4, 27)))
        assertEquals(emptyList<Reading>(), CcdDecoder.decode(message(0x33, 1, 2)))
        assertEquals(emptyList<Reading>(), CcdDecoder.decode(intArrayOf()))
        assertEquals("no barometer reading", emptyList<Reading>(), CcdDecoder.decode(message(0x54, 0xFF, 0xFF)))
    }

    /** Worked out by hand from the ChryslerScanner scales. */
    @Test
    fun odometerIdleTankAndThrottle() {
        assertEquals(100_000 * 1.609344, values(0xCE, 0x2F, 0xAF, 0x08, 0x00)[CcdDecoder.ID_ODOMETER]!!, 0.01)
        assertEquals(100 * 1.609344, values(0xEE, 0, 0x18, 0x6A)[CcdDecoder.ID_TRIP_METER]!!, 0.01)
        assertEquals(752.0, values(0xCC, 0, 94)[CcdDecoder.ID_IDLE_TARGET]!!, 0.0)
        assertEquals("no target", emptyMap<Int, Double>(), values(0xCC, 0, 0xFF))
        assertEquals(37.85, values(0x95, 0, 80)[CcdDecoder.ID_FUEL_LITRES]!!, 0.01)
        assertEquals(0.98, values(0x42, 50, 0)[CcdDecoder.ID_THROTTLE_VOLTS]!!, 0.001)
        assertEquals(96.56, values(0x42, 0, 120)[CcdDecoder.ID_CRUISE_SPEED]!!, 0.01)
        assertEquals(32.0, values(0x54, 240, 160)[CcdDecoder.ID_INTAKE_AIR_54]!!, 0.0)
    }

    @Test
    fun everySignalIsInTheCatalogue() {
        for (id in CcdDecoder.ids) {
            val n = when (id) { 0x0C, 0xCE -> 4; 0xEE -> 3; 0x25 -> 1; else -> 2 }
            val readings = CcdDecoder.decode(message(id, *IntArray(n) { 100 }))
            assertTrue("%02X".format(id), readings.isNotEmpty())
            readings.forEach { assertNotNull(PidCatalog.signal(it.signalId)) }
        }
    }

    @Test
    fun standardAnswersWinWhileTheyArrive() {
        val m = SourceMerger()
        val bus = listOf(Reading(PidCatalog.ID_RPM, 864.0), Reading(CcdDecoder.ID_OIL_PRESSURE, 40.0))
        assertEquals("only the bus so far", bus, m.fromBus(0, bus))
        m.fromObd(1_000, listOf(Reading(PidCatalog.ID_RPM, 850.0)))
        assertEquals(listOf(bus[1]), m.fromBus(2_000, bus))
        assertEquals("OBD went quiet", bus, m.fromBus(6_001, bus))
    }
}

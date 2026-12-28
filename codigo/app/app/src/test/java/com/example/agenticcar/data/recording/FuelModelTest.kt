package com.example.agenticcar.data.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelModelTest {

    // The Cherokee's 4.0 L straight six.
    private val displacement = 4.0

    private fun litresPerHour(mapKpa: Double, rpm: Double) =
        FuelModel.fromMafLh(FuelModel.speedDensityMafGs(mapKpa, intakeAirTempC = 35.0, rpm = rpm, displacementL = displacement))

    @Test
    fun warmIdle_isPlausible() =
        assertTrue("was ${litresPerHour(38.0, 750.0)}", litresPerHour(38.0, 750.0) in 1.0..3.5)

    @Test
    fun cruise90kmh_isPlausibleForAHeavyFourByFour() {
        val kmPerL = 90 / litresPerHour(50.0, 2_100.0)
        assertTrue("was $kmPerL", kmPerL in 6.0..14.0)
    }

    @Test
    fun mafConversion_matchesTheAirFuelRatio() =
        // 10 g/s of air at AFR 12.8 (Brazilian petrol with ethanol) is 0.781 g/s of fuel, 3.78 L/h at 745 g/L.
        assertEquals(3.78, FuelModel.fromMafLh(10.0), 0.05)
}

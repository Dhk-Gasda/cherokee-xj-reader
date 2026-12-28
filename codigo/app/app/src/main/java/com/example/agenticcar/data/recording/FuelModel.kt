package com.example.agenticcar.data.recording

/**
 * Fuel-flow models for petrol engines at stoichiometric mixture (lambda 1), with starting values for
 * the Cherokee's 4.0 on Brazilian petrol. The pump has the last word: see FuelMath.calibration.
 */
object FuelModel {
    /** Brazilian regular petrol with 32 % ethanol (August 2026) needs less air than pure petrol (14.7). */
    const val STOICH_AFR_PETROL = 12.8
    const val PETROL_DENSITY_G_PER_L = 745.0
    /** Assumed volumetric efficiency of the 4.0 across normal driving; not measured. */
    const val DEFAULT_VOLUMETRIC_EFFICIENCY = 0.75
    private const val R_AIR = 287.05 // J/(kg·K)

    /** Fuel flow in L/h from a measured air mass flow in g/s. */
    fun fromMafLh(mafGs: Double): Double = mafGs / (STOICH_AFR_PETROL * PETROL_DENSITY_G_PER_L) * 3600

    /**
     * Speed-density air mass flow in g/s for engines without a MAF sensor: the cylinders breathe
     * displacement × VE of air at manifold pressure and intake temperature every two revolutions.
     */
    fun speedDensityMafGs(
        mapKpa: Double,
        intakeAirTempC: Double,
        rpm: Double,
        displacementL: Double,
        volumetricEfficiency: Double = DEFAULT_VOLUMETRIC_EFFICIENCY,
    ): Double {
        val airDensityKgM3 = mapKpa * 1000 / (R_AIR * (intakeAirTempC + 273.15))
        val intakeM3PerSecond = displacementL / 1000 * volumetricEfficiency * rpm / 120
        return airDensityKgM3 * intakeM3PerSecond * 1000
    }
}

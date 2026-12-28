package com.example.agenticcar.alerts

import android.content.Context
import com.example.agenticcar.data.VehicleSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** The alarm levels: the ones typed on this phone, or else the defaults for the engine in the car's profile. */
@Singleton
class AlertSettings @Inject constructor(@ApplicationContext context: Context, private val vehicle: VehicleSettings) {
    private val prefs = context.getSharedPreferences("alerts", Context.MODE_PRIVATE)

    private val _thresholds = MutableStateFlow(load())
    val thresholds: StateFlow<AlertThresholds> = _thresholds.asStateFlow()

    val defaults: AlertThresholds get() = AlertThresholds.defaultFor(vehicle.profile.value.engine.setup)

    /** Call after the car's profile changes: levels nobody typed follow it. */
    fun profileChanged() {
        _thresholds.value = load()
    }

    fun reset() {
        prefs.edit().clear().apply()
        _thresholds.value = defaults
    }

    fun save(value: AlertThresholds) {
        if (!value.valid) return
        if (value == defaults) return reset()
        prefs.edit()
            .putString(COOLANT_ATTENTION, value.coolantAttentionC.toString())
            .putString(COOLANT_CRITICAL, value.coolantCriticalC.toString())
            .putString(CHARGING_LOW, value.chargingLowV.toString())
            .putString(CHARGING_HIGH, value.chargingHighV.toString())
            .putString(BATTERY_LOW, value.batteryLowV.toString())
            .apply()
        _thresholds.value = value
    }

    private fun load(): AlertThresholds {
        val d = defaults
        fun read(key: String, default: Double) = prefs.getString(key, null)?.toDoubleOrNull() ?: default
        val stored = AlertThresholds(
            coolantAttentionC = read(COOLANT_ATTENTION, d.coolantAttentionC),
            coolantCriticalC = read(COOLANT_CRITICAL, d.coolantCriticalC),
            chargingLowV = read(CHARGING_LOW, d.chargingLowV),
            chargingHighV = read(CHARGING_HIGH, d.chargingHighV),
            batteryLowV = read(BATTERY_LOW, d.batteryLowV),
        )
        // Version 1.0.0 stored its defaults when they were restored; those were nobody's choice.
        return if (stored.valid && stored != AlertThresholds()) stored else d
    }

    private companion object {
        const val COOLANT_ATTENTION = "coolant_attention_c"
        const val COOLANT_CRITICAL = "coolant_critical_c"
        const val CHARGING_LOW = "charging_low_v"
        const val CHARGING_HIGH = "charging_high_v"
        const val BATTERY_LOW = "battery_low_v"
    }
}

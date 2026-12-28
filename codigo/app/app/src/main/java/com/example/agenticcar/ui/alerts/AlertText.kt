package com.example.agenticcar.ui.alerts

import android.content.res.Resources
import com.example.agenticcar.R
import com.example.agenticcar.alerts.ActiveAlert
import com.example.agenticcar.alerts.AlertKind
import com.example.agenticcar.alerts.AlertLevel
import com.example.agenticcar.text.Units

data class AlertMessage(val title: String, val action: String)

/** What happened and what to do about it, for the banner and the notification. */
fun ActiveAlert.message(resources: Resources): AlertMessage {
    val critical = level == AlertLevel.CRITICAL
    val degrees = value?.let { Units.text(it, "°C") } ?: resources.getString(R.string.value_unknown)
    val volts = value?.let { "%.1f".format(it) } ?: resources.getString(R.string.value_unknown)
    fun text(title: Int, action: Int, arg: String? = null) =
        AlertMessage(if (arg == null) resources.getString(title) else resources.getString(title, arg), resources.getString(action))
    return when (kind) {
        AlertKind.OVERHEAT ->
            if (stale) text(R.string.alert_overheat_stale, R.string.alert_overheat_stale_action, degrees)
            else if (critical) text(R.string.alert_overheat_critical, R.string.alert_overheat_critical_action, degrees)
            else text(R.string.alert_overheat_attention, R.string.alert_overheat_attention_action, degrees)
        AlertKind.CHARGING_LOW ->
            if (critical) text(R.string.alert_charging_very_low, R.string.alert_charging_very_low_action, volts)
            else text(R.string.alert_charging_low, R.string.alert_charging_low_action, volts)
        AlertKind.CHARGING_HIGH -> text(R.string.alert_charging_high, R.string.alert_charging_high_action, volts)
        AlertKind.BATTERY_LOW -> text(R.string.alert_battery_low, R.string.alert_battery_low_action, volts)
        AlertKind.COOLANT_LOST -> text(R.string.alert_coolant_lost, R.string.alert_coolant_lost_action)
        AlertKind.VOLTAGE_LOST -> text(R.string.alert_voltage_lost, R.string.alert_voltage_lost_action)
        AlertKind.CONNECTION_LOST -> text(R.string.alert_connection_lost, R.string.alert_connection_lost_action)
    }
}

package com.example.agenticcar.text

import android.content.Context
import android.content.res.Resources
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The user's choice of units, kept on the phone. No choice means following the phone's country. */
object AppUnits {
    private const val PREFS = "units"
    private const val KEY = "choice"

    private val _current = MutableStateFlow(Units.system)
    val current: StateFlow<UnitSystem> = _current.asStateFlow()

    fun choice(context: Context): UnitSystem? {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        return UnitSystem.entries.firstOrNull { it.name == saved }
    }

    fun choose(context: Context, system: UnitSystem?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, system?.name).apply()
        apply(context)
    }

    fun apply(context: Context) {
        val device = Resources.getSystem().configuration.locales[0]
        Units.country = device.country
        Units.system = choice(context) ?: UnitSystem.forDevice(device)
        _current.value = Units.system
    }
}

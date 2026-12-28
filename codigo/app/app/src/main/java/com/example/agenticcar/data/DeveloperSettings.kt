package com.example.agenticcar.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** In-app developer options. Off by default; when on, simulated Cherokees are offered for testing without a car. */
@Singleton
class DeveloperSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, on).apply()
        _enabled.value = on
    }

    /** Keeps every message of the car's network in a file, to find out what the car really sends. */
    private val _rawBus = MutableStateFlow(prefs.getBoolean(KEY_RAW_BUS, false))
    val rawBus: StateFlow<Boolean> = _rawBus.asStateFlow()

    fun setRawBus(on: Boolean) {
        prefs.edit().putBoolean(KEY_RAW_BUS, on).apply()
        _rawBus.value = on
    }

    private companion object {
        const val PREFS = "developer"
        const val KEY_ENABLED = "developer_mode"
        const val KEY_RAW_BUS = "raw_bus"
    }
}

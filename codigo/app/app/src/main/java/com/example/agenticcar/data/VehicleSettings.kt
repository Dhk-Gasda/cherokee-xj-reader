package com.example.agenticcar.data

import com.example.agenticcar.text.tr
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class EngineSetup(private val text: String) {
    STOCK("Original"),
    TURBO("Turbo"),
    OTHER("Outra modificação");

    val label: String get() = tr(text)
}

/** Who runs the engine. The OBD plug only ever talks to the factory module. */
enum class EngineControl(private val text: String) {
    FACTORY("Só o módulo original"),
    ASSISTED("FuelTech ou outra, junto com o módulo original"),
    REPLACED("FuelTech ou outra, no lugar do módulo original");

    val label: String get() = tr(text)
}

/** What the engine was like, stored with each trip: readings from different engines must not be mixed up. */
data class EngineState(
    val setup: EngineSetup = EngineSetup.STOCK,
    val control: EngineControl = EngineControl.FACTORY,
    /** The factory module reads a manifold sensor that goes above 1 bar, and was recalibrated for it. */
    val boostSensor: Boolean = false,
) {
    val label: String
        get() = setup.label.lowercase() + when (control) {
            EngineControl.FACTORY -> ""
            EngineControl.ASSISTED -> tr(", com injeção programável junto")
            EngineControl.REPLACED -> tr(", com injeção programável no lugar do módulo")
        }

    fun encode() = "${setup.name}/${control.name}/${if (boostSensor) 1 else 0}"

    companion object {
        /** Trips from version 1.0.0 carry nothing: they are taken as the factory engine. */
        fun decode(text: String?): EngineState {
            val parts = text?.split('/') ?: return EngineState()
            return EngineState(
                EngineSetup.entries.firstOrNull { it.name == parts.getOrNull(0) } ?: EngineSetup.STOCK,
                EngineControl.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: EngineControl.FACTORY,
                parts.getOrNull(2) == "1",
            )
        }
    }
}

/** Facts about the car that OBD-II cannot report. */
data class VehicleProfile(
    val name: String = "Cherokee XJ",
    val year: Int? = REFERENCE_YEAR,
    /** Used for the speed-density fuel estimate; null disables it. */
    val displacementL: Double? = 4.0,
    val engine: EngineState = EngineState(),
    /** Free text for people and for Claude: injectors, turbo, tyres. */
    val notes: String = "",
) {
    val title: String get() = listOfNotNull(name.ifBlank { tr("Carro") }, year?.toString()).joinToString(" ")

    val valid: Boolean
        get() = (year == null || year in 1984..2030) && (displacementL == null || displacementL in MIN_L..MAX_L)

    companion object {
        /** The limits used by the check-up were gathered for the 1998 4.0. */
        const val REFERENCE_YEAR = 1998
        const val MIN_L = 0.5
        const val MAX_L = 8.0
    }
}

@Singleton
class VehicleSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("vehicle", Context.MODE_PRIVATE)

    private val _profile = MutableStateFlow(load())
    val profile: StateFlow<VehicleProfile> = _profile.asStateFlow()

    fun save(value: VehicleProfile) {
        if (!value.valid) return
        prefs.edit()
            .putString(NAME, value.name)
            .putInt(YEAR, value.year ?: 0)
            .putFloat(DISPLACEMENT, value.displacementL?.toFloat() ?: 0f)
            .putString(ENGINE, value.engine.encode())
            .putString(NOTES, value.notes)
            .apply()
        _profile.value = value
    }

    private fun load(): VehicleProfile {
        val d = VehicleProfile()
        return VehicleProfile(
            name = prefs.getString(NAME, null) ?: d.name,
            year = prefs.getInt(YEAR, VehicleProfile.REFERENCE_YEAR).takeIf { it > 0 },
            // Via the float's shortest decimal text: 1.2f.toDouble() would be 1.2000000476837158.
            displacementL = prefs.getFloat(DISPLACEMENT, 4.0f).takeIf { it > 0f }?.toString()?.toDouble(),
            engine = EngineState.decode(prefs.getString(ENGINE, null)),
            notes = prefs.getString(NOTES, null).orEmpty(),
        )
    }

    private companion object {
        const val NAME = "name"
        const val YEAR = "year"
        const val DISPLACEMENT = "engine_displacement_l"
        const val ENGINE = "engine_state"
        const val NOTES = "notes"
    }
}

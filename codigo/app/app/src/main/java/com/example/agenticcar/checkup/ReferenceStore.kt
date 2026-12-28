package com.example.agenticcar.checkup

import android.content.Context
import com.example.agenticcar.data.EngineState
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/** One marked trip for each state of the engine: the original keeps its own after the engine is changed. */
@Singleton
class ReferenceStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("checkup", Context.MODE_PRIVATE)

    fun get(engine: EngineState): Reference? =
        prefs.getString(PREFIX + engine.encode(), null)?.let { runCatching { decode(it) }.getOrNull() }
            ?: if (engine == EngineState()) fromFirstVersion() else null

    fun save(engine: EngineState, reference: Reference) =
        prefs.edit().putString(PREFIX + engine.encode(), encode(reference)).apply()

    /** Version 1.0.0 kept the fuel trims only. */
    private fun fromFirstVersion(): Reference? {
        if (!prefs.contains("normal_trip")) return null
        fun number(key: String) = prefs.getString(key, null)?.toDoubleOrNull()
        return Reference(prefs.getLong("normal_trip", 0), number("normal_trim_idle"), number("normal_trim_moving"), emptyList())
    }

    companion object {
        private const val PREFIX = "reference_"

        fun encode(r: Reference): String = JSONObject()
            .put("trip", r.tripId).putOpt("idle", r.idle).putOpt("moving", r.moving)
            .put("regimes", JSONArray(r.regimes.map { s ->
                JSONObject().put("regime", s.regime.name).put("s", s.seconds).putOpt("rpm", s.rpm).putOpt("coolant", s.coolantC)
                    .putOpt("volts", s.volts).putOpt("trim", s.trimPct).putOpt("map", s.mapKpa).putOpt("iat", s.intakeAirC)
            }))
            .toString()

        fun decode(text: String): Reference {
            val o = JSONObject(text)
            fun JSONObject.number(key: String) = if (has(key)) getDouble(key) else null
            val list = o.getJSONArray("regimes")
            return Reference(
                o.getLong("trip"), o.number("idle"), o.number("moving"),
                (0 until list.length()).map { list.getJSONObject(it) }.map { s ->
                    RegimeStats(
                        Regime.valueOf(s.getString("regime")), s.getInt("s"), s.number("rpm"), s.number("coolant"),
                        s.number("volts"), s.number("trim"), s.number("map"), s.number("iat"),
                    )
                },
            )
        }
    }
}

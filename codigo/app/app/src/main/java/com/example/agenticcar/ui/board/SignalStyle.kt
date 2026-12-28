package com.example.agenticcar.ui.board

import com.example.agenticcar.text.Units
import com.example.agenticcar.text.tr
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.protocol.obd.SignalDef
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10

/** How a signal is labelled, ranged and formatted on a tile. */
object SignalStyle {

    private val shortLabels = mapOf(
        "rpm" to "RPM",
        "speed" to "Velocidade",
        "coolant_temp" to "Água",
        "engine_load" to "Carga",
        "throttle_pos" to "Borboleta",
        "intake_map" to "Coletor",
        "intake_air_temp" to "Ar de admissão",
        "timing_advance" to "Avanço",
        "stft_b1" to "Ajuste curto",
        "ltft_b1" to "Ajuste longo",
        "stft_b2" to "Ajuste curto B2",
        "ltft_b2" to "Ajuste longo B2",
        "maf" to "MAF",
        "fuel_level" to "Tanque",
        "fuel_rate" to "Consumo",
        "fuel_rate_est" to "Consumo (est.)",
        "adapter_voltage" to "Bateria",
        "module_voltage" to "Tensão no módulo",
        "mil_on" to "Injeção",
        "dtc_count" to "Falhas",
        "run_time" to "Motor ligado",
        "gps_altitude" to "Altitude",
        "gps_speed" to "Velocidade GPS",
        "gps_bearing" to "Direção",
        "gps_accuracy" to "Precisão GPS",
        "road_grade" to "Inclinação",
        "ambient_temp" to "Ar externo",
        "baro_pressure" to "Barômetro",
        "ccd_oil_pressure" to "Óleo (?)",
        "ccd_fuel_level" to "Tanque (?)",
        "ccd_charge_target" to "Carga pedida",
        "ccd_limp_flags" to "Emergência",
        "ccd_second_temp" to "Ar ou bateria",
        "ccd_intake_air" to "Ar de admissão (rede)",
        "ccd_baro" to "Barômetro (rede)",
        "ccd_brake" to "Freio",
        "ccd_ac" to "Ar-condicionado",
    )

    /** Display ranges for gauges and bars; anything else auto-ranges from what it has seen. */
    private val ranges = mapOf(
        "rpm" to (0.0 to 6_000.0),
        "speed" to (0.0 to 180.0),
        "gps_speed" to (0.0 to 200.0),
        "coolant_temp" to (40.0 to 120.0),
        "engine_load" to (0.0 to 100.0),
        "throttle_pos" to (0.0 to 100.0),
        "intake_map" to (0.0 to 120.0),
        "intake_air_temp" to (-10.0 to 70.0),
        "timing_advance" to (-10.0 to 50.0),
        "stft_b1" to (-25.0 to 25.0),
        "ltft_b1" to (-25.0 to 25.0),
        "stft_b2" to (-25.0 to 25.0),
        "ltft_b2" to (-25.0 to 25.0),
        "maf" to (0.0 to 100.0),
        "fuel_level" to (0.0 to 100.0),
        "fuel_rate" to (0.0 to 20.0),
        "fuel_rate_est" to (0.0 to 40.0),
        "adapter_voltage" to (11.0 to 15.0),
        "module_voltage" to (11.0 to 15.0),
        "road_grade" to (-15.0 to 15.0),
        "mil_on" to (0.0 to 1.0),
        "ccd_oil_pressure" to (0.0 to 80.0),
        "ccd_fuel_level" to (0.0 to 100.0),
    )

    /** Default level at which a [TileType.LAMP] lights. */
    private val lampThresholds = mapOf(
        "mil_on" to 1.0,
        "dtc_count" to 1.0,
        "coolant_temp" to 110.0,
        "rpm" to 5_000.0,
        "engine_load" to 90.0,
        "adapter_voltage" to 15.2,
    )

    fun def(signalId: Int): SignalDef? = PidCatalog.signal(signalId)

    fun label(signalId: Int): String {
        val def = def(signalId) ?: return tr("Sinal %04X").format(signalId)
        return shortLabels[def.key]?.let { tr(it) } ?: def.name.substringBefore(" (").substringBefore(",")
    }

    fun unit(signalId: Int): String = def(signalId)?.unit?.takeUnless { it in setOf("bool", "code", "count", "bitmask", "raw") }?.let(Units::name).orEmpty()

    /** A stored value in the units in use. */
    fun shown(signalId: Int, value: Double): Double = Units.shown(value, def(signalId)?.unit.orEmpty())

    /** The way back, for a figure the user typed. */
    fun stored(signalId: Int, shown: Double): Double = Units.metric(shown, def(signalId)?.unit.orEmpty())

    /** Decimals that show the stored resolution of the signal in the units in use. */
    fun decimals(signalId: Int): Int =
        Units.decimals(ceil(-log10(def(signalId)?.resolution ?: 1.0) - 1e-9).toInt().coerceIn(0, 6), def(signalId)?.unit.orEmpty())

    /** Display range for [tile], in the stored units like the values themselves: the tile's override, else the signal default, else [observed] padded. */
    fun range(tile: Tile, observed: ClosedFloatingPointRange<Double>? = null): ClosedFloatingPointRange<Double> {
        val default = def(tile.signalId)?.key?.let(ranges::get)
        var lo = tile.min ?: default?.first ?: observed?.start ?: 0.0
        var hi = tile.max ?: default?.second ?: observed?.endInclusive ?: 100.0
        if (tile.min == null && default == null && observed != null) {
            val pad = (observed.endInclusive - observed.start).coerceAtLeast(1.0) * 0.1
            lo = observed.start - pad
            hi = observed.endInclusive + pad
        }
        if (hi <= lo) hi = lo + 1.0
        return lo..hi
    }

    fun lampThreshold(tile: Tile): Double = tile.max ?: def(tile.signalId)?.key?.let(lampThresholds::get) ?: 1.0

    fun format(signalId: Int, value: Double?): String {
        if (value == null || !value.isFinite()) return "—"
        val def = def(signalId)
        val resolution = def?.resolution ?: 1.0
        val v = shown(signalId, value)
        val decimals = when {
            abs(v) >= 1_000 -> 0
            resolution >= 1.0 -> Units.decimals(0, def?.unit.orEmpty())
            resolution >= 0.1 -> Units.decimals(1, def?.unit.orEmpty())
            resolution >= 0.01 -> 2
            else -> 5
        }
        return String.format(Locale.getDefault(), "%.${decimals}f", v)
    }
}

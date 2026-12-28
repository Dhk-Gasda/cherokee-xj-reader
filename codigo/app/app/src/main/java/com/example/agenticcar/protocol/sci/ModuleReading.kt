package com.example.agenticcar.protocol.sci

import com.example.agenticcar.text.tr
import kotlin.math.abs

/**
 * What the engine module said on Chrysler's own line (SCI, SAE J2610), kept as it came.
 *
 * The meanings come from the Chrysler Scanner project (László Dániel, GPL-3.0), written down for the SBEC3
 * module. The 1998 Cherokee most likely has another one (JTEC), and nobody has compared the two on this car.
 * So [verified] asks the car itself: the figures only count when temperature and voltage read this way match
 * those read another way at about the same moment.
 */
data class ModuleReading(
    /** Fault numbers; null when the module did not answer, which is not the same as none. */
    val stored: List<Int>?,
    val pending: List<Int>?,
    val oneTrip: List<Int>?,
    /** Raw byte of each figure asked for. */
    val values: Map<Int, Int>,
    /** Coolant and battery by the usual way, close to the moment of this reading. */
    val coolantC: Double? = null,
    val volts: Double? = null,
) {
    val answered: Boolean get() = stored != null || pending != null || oneTrip != null || values.isNotEmpty()

    fun value(id: Int): Double? = values[id]?.let { raw -> ModuleValues.byId[id]?.convert?.invoke(raw) }

    val verified: Boolean
        get() {
            val c = value(ModuleValues.COOLANT) ?: return false
            val v = value(ModuleValues.BATTERY) ?: return false
            return coolantC != null && volts != null && abs(c - coolantC) <= COOLANT_MARGIN_C && abs(v - volts) <= VOLTS_MARGIN
        }

    fun encode(): String = buildList {
        fun list(key: String, codes: List<Int>?) = codes?.let { c -> add("$key=" + c.joinToString(",") { it.hex() }) }
        list("10", stored)
        list("11", pending)
        list("2E", oneTrip)
        if (values.isNotEmpty()) add("14=" + values.toSortedMap().entries.joinToString(",") { "${it.key.hex()}:${it.value.hex()}" })
        coolantC?.let { add("c=$it") }
        volts?.let { add("v=$it") }
    }.joinToString(";")

    companion object {
        private const val COOLANT_MARGIN_C = 5.0
        private const val VOLTS_MARGIN = 0.7

        fun Int.hex() = "%02X".format(this)

        fun decode(text: String): ModuleReading {
            val parts = text.split(';').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            fun list(key: String) = parts[key]?.split(',')?.mapNotNull { it.toIntOrNull(16) }
            val values = parts["14"].orEmpty().split(',').mapNotNull { pair ->
                val (id, raw) = pair.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
                (id.toIntOrNull(16) ?: return@mapNotNull null) to (raw.toIntOrNull(16) ?: return@mapNotNull null)
            }.toMap()
            return ModuleReading(list("10"), list("11"), list("2E"), values, parts["c"]?.toDoubleOrNull(), parts["v"]?.toDoubleOrNull())
        }
    }
}

/** The only things ever asked on this line. All are readings; the board's program refuses anything else too. */
object SciQuery {
    val STORED = intArrayOf(0x10)
    val PENDING = intArrayOf(0x11)
    val ONE_TRIP = intArrayOf(0x2E)
    fun figure(id: Int) = intArrayOf(0x14, id)

    /** Markers inside a list of codes, not faults. */
    private val MARKERS = setOf(0xFD, 0xFE)

    /** `10 code code ... FE sum`. Null when it is not whole. */
    fun codeList(command: Int, answer: IntArray): List<Int>? {
        if (answer.size < 3 || answer[0] != command) return null
        if (answer.dropLast(1).sum() and 0xFF != answer.last()) return null
        return answer.toList().subList(1, answer.size - 1).filterNot { it in MARKERS }
    }

    /** `11 code code`, without a sum; zero means none. */
    fun pending(answer: IntArray): List<Int>? {
        if (answer.size != 3 || answer[0] != 0x11) return null
        return answer.drop(1).filterNot { it in MARKERS || it == 0 }
    }

    /** `14 id value`. */
    fun figure(id: Int, answer: IntArray): Int? = answer.takeIf { it.size == 3 && it[0] == 0x14 && it[1] == id }?.get(2)
}

class ModuleValue(val id: Int, private val text: String, private val unitText: String, val decimals: Int, val convert: (Int) -> Double) {
    val label: String get() = tr(text)
    val unit: String get() = tr(unitText)
}

/** The figures worth asking a naturally aspirated 4.0 for. */
object ModuleValues {
    const val COOLANT = 0x05
    const val TPS_MINIMUM = 0x08
    const val BATTERY = 0x0A
    const val RPM = 0x11
    const val CHARGE_TARGET = 0x24

    private fun volts(id: Int, label: String) = ModuleValue(id, label, "V", 2) { it * 0.0196 }
    private fun celsius(id: Int, label: String) = ModuleValue(id, label, "°C", 0) { it - 128.0 }
    private fun kpa(id: Int, label: String) = ModuleValue(id, label, "kPa", 0) { it * 0.059756 * 6.894757 }

    val all = listOf(
        // These two first: they tell whether the rest can be believed.
        celsius(COOLANT, "Água"),
        ModuleValue(BATTERY, "Bateria", "V", 1) { it * 0.0625 },
        ModuleValue(CHARGE_TARGET, "Tensão de carga pedida", "V", 1) { it * 0.0625 },
        ModuleValue(RPM, "Rotação", "rpm", 0) { it * 32.0 },
        kpa(0x0B, "Pressão do coletor"),
        kpa(0x0F, "Pressão do ar ambiente"),
        celsius(0x1B, "Ar de admissão"),
        celsius(0x2D, "Ambiente ou bateria"),
        ModuleValue(0x0C, "Motor da marcha lenta, posição pedida", "passos", 0) { it.toDouble() },
        ModuleValue(0x0E, "Ajuste longo de combustível", "%", 1) { if (it >= 0x80) it * 0.196 - 50 else it * 0.196 },
        ModuleValue(0x47, "Avanço da ignição", "°", 1) { it * 0.5 },
        ModuleValue(0x5C, "Carga do motor", "%", 0) { it * 0.3921568627 },
        volts(TPS_MINIMUM, "Sensor da borboleta, mínimo"),
        volts(0x07, "Sensor da borboleta"),
        volts(0x06, "Sensor da água"),
        volts(0x1C, "Sensor do ar de admissão"),
        volts(0x40, "Sensor de pressão do coletor"),
        volts(0x01, "Sensor de temperatura da bateria"),
        volts(0x02, "Sonda antes do catalisador"),
        volts(0x3F, "Sonda depois do catalisador"),
        volts(0x4E, "Boia do tanque"),
    )
    val byId = all.associateBy { it.id }
}

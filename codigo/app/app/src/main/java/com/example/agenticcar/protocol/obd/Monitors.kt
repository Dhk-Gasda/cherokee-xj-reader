package com.example.agenticcar.protocol.obd

import com.example.agenticcar.text.tr

/** One of the engine computer's self-tests. Until it is [complete], "no codes" says nothing about that system. */
data class Monitor(val name: String, val complete: Boolean)

/** Self-test status from Mode 01 PID 01, bytes B, C and D, for petrol engines. */
object Monitors {
    private val continuous = listOf("falha de combustão", "sistema de combustível", "componentes elétricos")
    private val perTrip = listOf(
        "catalisador", "aquecimento do catalisador", "vapores do tanque", "ar secundário",
        "ar-condicionado", "sondas lambda", "aquecedores das sondas", "EGR",
    )

    /** Only the tests this car has. [packed] is `B shl 16 or (C shl 8) or D`. */
    fun decode(packed: Int): List<Monitor> {
        val b = packed shr 16 and 0xFF
        val c = packed shr 8 and 0xFF
        val d = packed and 0xFF
        return continuous.mapIndexedNotNull { i, name -> if (b shr i and 1 == 1) Monitor(tr(name), b shr (i + 4) and 1 == 0) else null } +
            perTrip.mapIndexedNotNull { i, name -> if (c shr i and 1 == 1) Monitor(tr(name), d shr i and 1 == 0) else null }
    }
}

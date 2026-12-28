package com.example.agenticcar.protocol.obd

/**
 * The engine's readings at the moment a trouble code was set (Mode 02), as `signal id -> value`.
 * The car keeps one frame, for the code named in [code].
 */
data class FreezeFrame(val code: String, val values: Map<Int, Double>) {

    fun encode(): String = "$code|" + values.entries.joinToString(",") { "${it.key}=${it.value}" }

    companion object {
        /** What is worth asking for, one request each: load, coolant, fuel trims, manifold pressure, rpm, speed. */
        val PIDS = listOf(0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D)

        fun decode(text: String): FreezeFrame? {
            val (code, values) = text.split('|', limit = 2).takeIf { it.size == 2 } ?: return null
            return FreezeFrame(
                code,
                values.split(',').mapNotNull { pair ->
                    val id = pair.substringBefore('=').toIntOrNull() ?: return@mapNotNull null
                    val value = pair.substringAfter('=', "").toDoubleOrNull() ?: return@mapNotNull null
                    id to value
                }.toMap(),
            )
        }
    }
}

package com.example.agenticcar.service.board

import com.example.agenticcar.protocol.board.BoardProgram
import com.example.agenticcar.protocol.board.BoardResult
import com.example.agenticcar.protocol.board.number
import java.io.ByteArrayOutputStream

/** The memory of the simulated board where its program is kept. Answers like the board's program 0.1.7. */
class SimulatedProgram(@Volatile var version: String = "0.1.6") {
    /** The BOOT button was touched less than two minutes ago. */
    @Volatile var touched = true
    @Volatile var engineOn = false
    /** The new program does not work: after the restart the old one answers. */
    @Volatile var newOneFails = false

    private var size = 0
    private val got = ByteArrayOutputStream()

    fun answer(type: Int, data: IntArray): List<Int> = when (type) {
        0x70 -> when {
            engineOn -> listOf(BoardResult.ENGINE_ON)
            !touched -> listOf(BoardResult.NOT_ALLOWED)
            else -> {
                size = data.number(0, 4).toInt()
                got.reset()
                listOf(BoardResult.OK)
            }
        }
        0x71 -> {
            val at = data.number(0, 4).toInt()
            val block = data.copyOfRange(4, data.size)
            val ok = when {
                at == got.size() && at + block.size <= size -> { block.forEach(got::write); true }
                else -> at + block.size <= got.size()
            }
            listOf(if (ok) BoardResult.OK else BoardResult.INVALID) + List(4) { got.size() shr 8 * it and 0xFF }
        }
        0x72 -> {
            val program = if (got.size() == size) BoardProgram.parse(got.toByteArray()) else null
            if (program == null) listOf(BoardResult.INTERNAL) else {
                touched = false
                if (!newOneFails) version = program.version
                listOf(BoardResult.OK)
            }
        }
        else -> { got.reset(); size = 0; listOf(BoardResult.OK) }
    }
}

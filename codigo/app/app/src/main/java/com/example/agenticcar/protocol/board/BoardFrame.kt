package com.example.agenticcar.protocol.board

/** One message between the phone and our own reader board. */
class BoardFrame(val type: Int, val seq: Int, val data: IntArray)

/**
 * Frame of the board protocol, version 1, the same over Bluetooth LE and USB. Numbers are little-endian:
 *
 * ```
 * AA 55 | version | type | seq (2) | size (2) | data | CRC-16/CCITT-FALSE from version to the end of data (2)
 * ```
 */
object BoardCodec {
    const val VERSION = 1
    const val MAX_DATA = 512
    internal const val HEADER = 8
    internal const val START_1 = 0xAA
    internal const val START_2 = 0x55

    fun encode(type: Int, seq: Int, data: IntArray = IntArray(0)): ByteArray {
        require(data.size <= MAX_DATA) { "Dados maiores que $MAX_DATA bytes" }
        val body = intArrayOf(VERSION, type, seq and 0xFF, seq shr 8 and 0xFF, data.size and 0xFF, data.size shr 8) + data
        val crc = crc16(body, 0, body.size)
        return (intArrayOf(START_1, START_2) + body + intArrayOf(crc and 0xFF, crc shr 8)).toBytes()
    }

    fun crc16(bytes: IntArray, from: Int, to: Int): Int {
        var crc = 0xFFFF
        for (i in from until to) {
            crc = crc xor (bytes[i] shl 8)
            repeat(8) { crc = (if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1) and 0xFFFF }
        }
        return crc
    }
}

fun IntArray.toBytes(): ByteArray = ByteArray(size) { this[it].toByte() }

/** Little-endian number of [size] bytes at [at]. */
fun IntArray.number(at: Int, size: Int): Long = (0 until size).fold(0L) { acc, i -> acc or (this[at + i].toLong() shl (8 * i)) }

/**
 * Finds the frames in a stream of bytes cut anywhere. After a damaged frame it moves on by a single byte,
 * so a good frame that follows, or sits inside the garbage, is still found.
 */
class BoardDecoder {
    private var buffer = IntArray(0)

    /** Frames thrown away because of their size or CRC. */
    var damaged = 0
        private set

    fun feed(chunk: ByteArray): List<BoardFrame> {
        buffer += IntArray(chunk.size) { chunk[it].toInt() and 0xFF }
        val out = ArrayList<BoardFrame>()
        var i = 0
        while (true) {
            while (i < buffer.size && !startsAt(i)) i++
            if (buffer.size - i < BoardCodec.HEADER) break
            val size = buffer.number(i + 6, 2).toInt()
            val end = i + BoardCodec.HEADER + size
            if (size > BoardCodec.MAX_DATA) {
                damaged++
                i++
                continue
            }
            if (buffer.size < end + 2) {
                // A whole good frame further on proves that this start was false; waiting for it to fill up
                // would hold the good ones back.
                val next = (i + 1 until buffer.size).firstOrNull(::wholeFrameAt) ?: break
                damaged++
                i = next
                continue
            }
            if (BoardCodec.crc16(buffer, i + 2, end) != buffer.number(end, 2).toInt()) {
                damaged++
                i++
                continue
            }
            // Another version may give the data another meaning.
            if (buffer[i + 2] == BoardCodec.VERSION) {
                out += BoardFrame(buffer[i + 3], buffer.number(i + 4, 2).toInt(), buffer.copyOfRange(i + BoardCodec.HEADER, end))
            }
            i = end + 2
        }
        buffer = buffer.copyOfRange(i, buffer.size)
        return out
    }

    private fun wholeFrameAt(i: Int): Boolean {
        if (buffer.size - i < BoardCodec.HEADER || !startsAt(i)) return false
        val end = i + BoardCodec.HEADER + buffer.number(i + 6, 2).toInt()
        return end + 2 <= buffer.size && BoardCodec.crc16(buffer, i + 2, end) == buffer.number(end, 2).toInt()
    }

    /** True also for a lone first byte at the very end: its second half may still be on the way. */
    private fun startsAt(i: Int) =
        buffer[i] == BoardCodec.START_1 && (i + 1 == buffer.size || buffer[i + 1] == BoardCodec.START_2)
}

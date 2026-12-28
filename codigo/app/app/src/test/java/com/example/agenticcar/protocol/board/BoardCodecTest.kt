package com.example.agenticcar.protocol.board

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Against exemplos.json, the frames written by the board side's own reference script. */
class BoardCodecTest {
    private class Example(val type: Int, val seq: Int, val data: IntArray, val frame: ByteArray)

    private val examples = checkNotNull(javaClass.getResource("/board/exemplos.json")).readText().split("},").map { row ->
        fun field(name: String) = checkNotNull(Regex("\"$name\":\\s*\"?([0-9a-f]+)").find(row)).groupValues[1]
        fun hex(s: String) = s.chunked(2).map { it.toInt(16) }.toIntArray()
        Example(field("tipo").toInt(), field("seq").toInt(), hex(field("dados_hex")), hex(field("quadro_hex")).toBytes())
    }
    private val stream = examples.fold(ByteArray(0)) { acc, e -> acc + e.frame }

    private fun BoardFrame.key() = Triple(type, seq, data.toList())
    private val expected = examples.map { Triple(it.type, it.seq, it.data.toList()) }

    @Test
    fun crcIsTheAgreedOne() {
        val check = "123456789".map { it.code }.toIntArray()
        assertEquals(0x29B1, BoardCodec.crc16(check, 0, check.size))
    }

    @Test
    fun writesTheSameBytes() {
        assertEquals(16, examples.size)
        for (e in examples) assertEquals(e.frame.toList(), BoardCodec.encode(e.type, e.seq, e.data).toList())
    }

    @Test
    fun readsTheStreamHoweverItIsCut() {
        for (step in listOf(1, 7, 20, 244, stream.size)) {
            val decoder = BoardDecoder()
            val got = stream.toList().chunked(step).flatMap { decoder.feed(it.toByteArray()) }.map { it.key() }
            assertEquals("pieces of $step", expected, got)
            assertEquals(0, decoder.damaged)
        }
    }

    @Test
    fun garbageAndDamagedFrames_doNotHideTheGoodOnes() {
        val dirty = byteArrayOf(0, 0xAA.toByte(), 0x13) + stream.copyOf(10) + stream
        assertEquals(expected.drop(1), BoardDecoder().feed(dirty).map { it.key() }.takeLast(expected.size - 1))

        val broken = examples[0].frame.clone().also { it[8] = 9 }
        val decoder = BoardDecoder()
        assertEquals(expected, decoder.feed(broken + stream).map { it.key() })
        assertEquals(1, decoder.damaged)
    }

    @Test
    fun understandsHelloAndHeartbeat() {
        val hello = BoardHello.parse(examples.first { it.type == 0x81 }.data)!!
        assertEquals(1, hello.version)
        assertEquals("0.1.0", hello.firmware)
        assertEquals("XJ-0001", hello.serial)
        assertTrue(hello.can(BoardHello.CCD) && hello.can(BoardHello.OBD) && hello.can(BoardHello.BATTERY))

        val beats = examples.filter { it.type == BoardNotice.HEARTBEAT }.map { Heartbeat.parse(it.data)!! }
        assertEquals(listOf(13.82, 12.10), beats.map { it.batteryV })
        assertEquals(listOf(CcdState.ALIVE, CcdState.SILENT), beats.map { it.ccd })
    }

    /**
     * Sending on the CCD network, the SCI line and programming the car need a decision of the owner first.
     * 70 to 73 replace the program of the board itself, by the owner's decision of 2026-12-28; the car hears nothing of it.
     */
    @Test
    fun appHasNoWritingRequests() {
        assertEquals(setOf(0x01, 0x10, 0x11, 0x20, 0x30, 0x31, 0x32, 0x50, 0x51, 0x70, 0x71, 0x72, 0x73), BoardRequest.entries.map { it.type }.toSet())
    }
}

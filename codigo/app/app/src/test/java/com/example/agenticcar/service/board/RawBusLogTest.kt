package com.example.agenticcar.service.board

import com.example.agenticcar.protocol.board.BoardRequest
import com.example.agenticcar.service.SimScenario
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class RawBusLogTest {
    @get:Rule val folder = TemporaryFolder()
    private var now = 1_800_000_000_000L

    private fun log(maxBytes: Long = 1_000_000) = RawBusLog(File(folder.root, "rede"), maxBytes) { now }

    @Test
    fun keepsTheBytesAndMarksTheWrongSums() {
        val log = log()
        log.open(simulated = false).use {
            it.onMessage(1_234, 0, intArrayOf(0x33, 0x0A, 0x3D))
            it.onMessage(1_300, 1, intArrayOf(0xE4, 0, 0))
        }
        val lines = log.latest()!!.readLines()
        assertEquals("hora;ms da placa;soma certa;mensagem", lines[0])
        assertTrue(lines[1], lines[1].endsWith(";1234;sim;33 0A 3D"))
        assertTrue(lines[2], lines[2].endsWith(";1300;não;E4 00 00"))
    }

    @Test
    fun aConnectionWithoutMessagesLeavesNoFile() {
        val log = log()
        log.open(simulated = false).close()
        assertNull(log.latest())
    }

    @Test
    fun stopsAtTheLimitAndKeepsTheLastFive() {
        val log = log(maxBytes = 300)
        repeat(8) {
            now += 1_000
            log.open(simulated = true).use { s -> repeat(100) { s.onMessage(0, 0, intArrayOf(1, 2, 3)) } }
        }
        val files = File(folder.root, "rede").listFiles()!!
        assertEquals(5, files.size)
        assertTrue(files.all { it.length() < 500 && it.name.endsWith("_simulada.csv") })
    }

    /** The link asks the board for everything, known or not, only while a record is being kept. */
    @Test
    fun recordingAsksForEveryMessage() = runTest {
        for (recording in listOf(false, true)) {
            val board = SimulatedBoardTransport(SimScenario.BOARD, { currentTime }, Random(1))
            val seen = ArrayList<Int>()
            val link = BoardLink(board, rawSink = if (recording) RawBusSink { _, _, m -> seen += m[0] } else null) { currentTime }
            link.connect("x")
            delay(3_000)
            link.close()
            val filter = board.received.first { it.first == BoardRequest.CCD_FILTER.type }.second
            assertEquals(recording, filter.isEmpty())
            assertEquals(recording, 0xE4 in seen)
        }
    }
}

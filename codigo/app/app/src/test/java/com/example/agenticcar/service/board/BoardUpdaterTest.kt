package com.example.agenticcar.service.board

import com.example.agenticcar.protocol.board.BoardCodec
import com.example.agenticcar.protocol.board.BoardDecoder
import com.example.agenticcar.protocol.board.BoardProgram
import com.example.agenticcar.service.SimScenario
import com.example.agenticcar.text.Language
import com.example.agenticcar.text.Texts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class BoardUpdaterTest {
    private val file = File("src/main/assets/placa/leitor-xj.bin").readBytes()
    private val address = SimScenario.BOARD.address
    private val board = SimulatedProgram("0.1.6")
    private val updater = BoardUpdater { file }

    /** Another test may have left the app in English. */
    @Before
    fun portuguese() {
        Texts.language = Language.PORTUGUESE
    }

    /** The board of the simulation, with a link that may lose or spoil what goes through it. */
    private inner class Wire(
        val real: SimulatedBoardTransport,
        val change: (type: Int, count: Int) -> Boolean = { _, _ -> true },
    ) : BoardTransport by real {
        private val decoder = BoardDecoder()
        private var count = 0
        override suspend fun write(bytes: ByteArray) {
            for (frame in decoder.feed(bytes)) {
                if (change(frame.type, count++)) real.write(BoardCodec.encode(frame.type, frame.seq, frame.data))
            }
        }
    }

    private fun TestScope.open(change: (Int, Int) -> Boolean = { _, _ -> true }): BoardLink {
        val transport = SimulatedBoardTransport(SimScenario.BOARD, { currentTime }, Random(1), program = board)
        return BoardLink(Wire(transport, change), onHello = { updater.onHello(address, it) }, clock = { currentTime })
    }

    @Test
    fun theFileInTheAppIsAProgramForTheBoard() {
        val program = BoardProgram.parse(file)
        assertNotNull(program)
        assertEquals("0.1.7", program!!.version)
        assertTrue(program.isNewerThan("0.1.6") && program.isNewerThan("0.0.9"))
        assertFalse(program.isNewerThan("0.1.7") || program.isNewerThan("0.1.10") || program.isNewerThan("1.0.0") || program.isNewerThan("teste"))
        assertNull("one wrong bit", BoardProgram.parse(file.copyOf().also { it[file.size / 2] = (it[file.size / 2].toInt() xor 1).toByte() }))
        assertNull("cut short", BoardProgram.parse(file.copyOf(file.size - 100)))
        assertNull(BoardProgram.parse(ByteArray(0)))
    }

    @Test
    fun wholeUpdate() = runTest {
        val seen = ArrayList<BoardUpdateState>()
        val watching = backgroundScope.launch { updater.state.collect { seen += it } }
        updater.run(address) { open() }
        runCurrent()
        watching.cancel()
        assertEquals(BoardUpdateState.Done("0.1.7"), updater.state.value)
        assertEquals("0.1.7", updater.board.value?.firmware)
        assertTrue(updater.board.value!!.updatable)
        assertTrue(BoardUpdateState.Checking in seen)
        val percents = seen.filterIsInstance<BoardUpdateState.Sending>().map { it.percent }
        assertEquals(percents.sorted(), percents)
        assertEquals(100, percents.last())
    }

    @Test
    fun lostPiecesAreSentAgain() = runTest {
        // One request in ten never arrives.
        updater.run(address) { open { type, n -> type != 0x71 || n % 10 != 3 } }
        assertEquals(BoardUpdateState.Done("0.1.7"), updater.state.value)
    }

    @Test
    fun boardThatRefusesKeepsItsProgram() = runTest {
        board.touched = false
        updater.run(address) { open() }
        assertTrue("BOOT" in (updater.state.value as BoardUpdateState.Failed).message)
        board.touched = true
        board.engineOn = true
        updater.run(address) { open() }
        assertTrue("motor" in (updater.state.value as BoardUpdateState.Failed).message)
        assertEquals("0.1.6", board.version)
    }

    @Test
    fun linkLostHalfWay() = runTest {
        lateinit var transport: SimulatedBoardTransport
        var sent = 0
        updater.run(address) {
            transport = SimulatedBoardTransport(SimScenario.BOARD, { currentTime }, Random(1), program = board)
            BoardLink(Wire(transport) { type, _ -> if (type == 0x71 && ++sent == 300) { transport.close(); throw IOException("caiu") } else true }, clock = { currentTime })
        }
        assertTrue(updater.state.value.toString(), updater.state.value is BoardUpdateState.Failed)
        assertEquals("0.1.6", board.version)
        updater.run(address) { open() }
        assertEquals("a new try starts over", BoardUpdateState.Done("0.1.7"), updater.state.value)
    }

    @Test
    fun programThatDoesNotWorkIsTold() = runTest {
        board.newOneFails = true
        updater.run(address) { open() }
        assertEquals(BoardUpdateState.WentBack("0.1.6"), updater.state.value)
    }

    @Test
    fun boardThatDoesNotComeBackIsTold() = runTest {
        var links = 0
        updater.run(address) { if (++links == 1) open() else open { _, _ -> false } }
        assertTrue("5 minutos" in (updater.state.value as BoardUpdateState.Failed).message)
    }

    @Test
    fun cancelledHalfWay() = runTest {
        val job = async { updater.run(address) { open() } }
        while (job.isActive && ((updater.state.value as? BoardUpdateState.Sending)?.percent ?: 0) < 20) advanceTimeBy(10)
        assertTrue(job.isActive)
        job.cancel()
        runCurrent()
        assertEquals(BoardUpdateState.Idle, updater.state.value)
        assertEquals("0.1.6", board.version)
    }

    /** While the program goes through, nothing is asked of the car and the listening is not turned on again. */
    @Test
    fun theCarIsLeftAlone() = runTest {
        lateinit var transport: SimulatedBoardTransport
        val link = run {
            transport = SimulatedBoardTransport(SimScenario.BOARD, { currentTime }, Random(1), program = board)
            BoardLink(transport, clock = { currentTime })
        }
        link.connect(address)
        link.update(BoardProgram.parse(file)!!) {}
        val types = transport.received.map { it.first }
        assertEquals(setOf(0x71), types.subList(types.indexOf(0x70) + 1, types.indexOf(0x72)).toSet())
        link.close()
    }
}

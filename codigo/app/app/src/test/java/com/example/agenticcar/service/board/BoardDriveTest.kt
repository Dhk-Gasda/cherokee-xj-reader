package com.example.agenticcar.service.board

import com.example.agenticcar.alerts.AlertEngine
import com.example.agenticcar.alerts.AlertKind
import com.example.agenticcar.alerts.AlertLevel
import com.example.agenticcar.data.BoardMode
import com.example.agenticcar.data.recording.DtcKind
import com.example.agenticcar.data.recording.ObdSessionInfo
import com.example.agenticcar.data.recording.ObdSink
import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.protocol.ccd.CcdDecoder
import com.example.agenticcar.protocol.obd.FreezeFrame
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.protocol.sci.ModuleReading
import com.example.agenticcar.service.BoardTakenException
import com.example.agenticcar.service.CarSilentException
import com.example.agenticcar.service.ObdSession
import com.example.agenticcar.service.SimScenario
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.random.Random

/** The app's own session and alarms, fed by the simulated board through the real bytes of the protocol. */
@OptIn(ExperimentalCoroutinesApi::class)
class BoardDriveTest {

    private class Sink : ObdSink {
        var info: ObdSessionInfo? = null
        val live = HashMap<Int, Double>()
        val times = HashMap<Int, ArrayList<Long>>()
        val codes = HashMap<DtcKind, List<String>>()
        val raised = LinkedHashMap<Pair<AlertKind, AlertLevel>, Long>()
        val lostAt = HashMap<Int, Long>()
        private val engine = AlertEngine()
        private var now = 0L

        override fun onSessionStarted(info: ObdSessionInfo) {
            this.info = info
            engine.onConnected(0)
        }

        override fun onReadings(timeMs: Long, readings: List<Reading>) {
            now = timeMs
            for (r in readings) {
                live[r.signalId] = r.value
                times.getOrPut(r.signalId) { ArrayList() } += timeMs
            }
            engine.onReadings(timeMs, readings)
            for (a in engine.active) raised.putIfAbsent(a.kind to a.level, timeMs)
        }

        override fun onDtcs(timeMs: Long, kind: DtcKind, codes: List<String>) {
            this.codes[kind] = codes
        }

        override fun onFreezeFrame(frame: FreezeFrame?) = Unit

        val modules = ArrayList<Pair<Long, ModuleReading>>()

        override fun onModule(reading: ModuleReading) {
            modules += now to reading
        }

        override fun onSignalsLost(signalIds: Set<Int>) {
            for (id in signalIds) if (live.remove(id) != null) lostAt[id] = now
        }

        fun longestGap(id: Int) = times.getValue(id).zipWithNext { a, b -> b - a }.max()
    }

    private class Ride(val sink: Sink, val board: SimulatedBoardTransport, val error: Throwable?, val endedAt: Long)

    private val modes = LinkedHashSet<BoardMode>()

    private fun ride(scenario: SimScenario, seconds: Int, script: suspend TestScope.(SimulatedBoardTransport) -> Unit = {}): Ride {
        lateinit var ride: Ride
        runTest {
            val sink = Sink()
            modes.clear()
            val board = SimulatedBoardTransport(scenario, { currentTime }, Random(1))
            val link = BoardLink(board, { modes += it }) { currentTime }
            var error: Throwable? = null
            val playing = launch { script(board) }
            try {
                link.connect(scenario.address)
                withTimeoutOrNull(seconds * 1_000L) { ObdSession(link, sink, "placa", true, { currentTime }, { currentTime }).run {} }
            } catch (e: IOException) {
                error = e
            }
            val end = currentTime
            playing.cancel()
            link.close()
            ride = Ride(sink, board, error, end)
        }
        return ride
    }

    @Test
    fun readsTheDiagnosisAndTheNetworkTogether() {
        val r = ride(SimScenario.BOARD, 300)
        assertEquals(null, r.error)
        assertEquals("3", r.sink.info!!.protocol)
        assertEquals("XJ-LEITOR 0.1.2", r.sink.info!!.adapterVersion)
        assertEquals(emptyList<String>(), r.sink.codes[DtcKind.STORED])
        for (id in listOf(PidCatalog.ID_COOLANT, PidCatalog.ID_RPM, PidCatalog.ADAPTER_VOLTAGE_ID, CcdDecoder.ID_OIL_PRESSURE, CcdDecoder.ID_FUEL_LEVEL)) {
            assertNotNull("signal %04X".format(id), r.sink.live[id])
            assertTrue("signal %04X gap ${r.sink.longestGap(id)}".format(id), r.sink.longestGap(id) < 8_000)
        }
        assertEquals(14.1, r.sink.live.getValue(PidCatalog.ADAPTER_VOLTAGE_ID), 0.05)
        assertTrue("${r.sink.raised}", r.sink.raised.isEmpty())
    }

    @Test
    fun onlyReadingRequestsReachTheBoard() {
        val r = ride(SimScenario.BOARD, 180)
        assertEquals(setOf(0x01, 0x10, 0x11, 0x20, 0x30, 0x31), r.board.received.map { it.first }.toSet())
        val modes = r.board.received.filter { it.first == 0x31 }.map { it.second[2] }.toSet()
        assertTrue("$modes", BoardLink.READ_MODES.containsAll(modes))
        val asked = r.board.received.filter { it.first == 0x20 }.map { it.second[10] }.toSet()
        assertEquals(setOf(0x10, 0x11, 0x14, 0x2E), asked)
    }

    @Test
    fun engineModule_isReadAtTheStartAndEveryTenMinutes() {
        val r = ride(SimScenario.BOARD_OVERHEAT, 700)
        assertEquals(null, r.error)
        assertEquals("${r.sink.modules}", 2, r.sink.modules.size)
        val (at, first) = r.sink.modules.first()
        assertTrue("at $at", at < 30_000)
        assertEquals(listOf(0xC7), first.stored)
        assertEquals(emptyList<Int>(), first.pending)
        assertTrue("$first", first.verified)
        assertTrue(0x32 in r.board.received.map { it.first })
        assertTrue("diagnosis comes back", r.sink.times.getValue(PidCatalog.ID_ENGINE_LOAD).last() > 690_000)
        assertTrue("gap ${r.sink.longestGap(PidCatalog.ID_COOLANT)}", r.sink.longestGap(PidCatalog.ID_COOLANT) < 8_000)
    }

    @Test
    fun silentEngineModule_isLeftAloneAfterThreeTries() {
        val r = ride(SimScenario.BOARD, 600) { it.moduleQuiet = true }
        assertEquals(null, r.error)
        assertTrue(r.sink.modules.isEmpty())
        assertEquals(9, r.board.received.count { it.first == 0x20 })
        assertNotNull(r.sink.live[PidCatalog.ID_ENGINE_LOAD])
    }

    @Test
    fun erasingAndActuatingAreRefused() = runTest {
        val board = SimulatedBoardTransport(SimScenario.BOARD, { currentTime }, Random(1))
        val link = BoardLink(board, { modes += it }) { currentTime }
        link.connect("x")
        for (command in listOf("04", "0800", "2F01", "3101")) {
            val refused = runCatching { link.execute(command) }.exceptionOrNull()
            assertTrue(command, refused is IllegalArgumentException)
        }
        assertFalse(board.received.any { it.first == 0x31 })
        link.close()
    }

    @Test
    fun overheatingRaisesTheSameAlarms() {
        val raised = ride(SimScenario.BOARD_OVERHEAT, 360).sink.raised
        assertTrue("$raised", (AlertKind.OVERHEAT to AlertLevel.ATTENTION) in raised)
        assertTrue("$raised", (AlertKind.OVERHEAT to AlertLevel.CRITICAL) in raised)
    }

    @Test
    fun withoutDiagnosis_theNetworkAloneKeepsTheGaugesAndTheAlarm() {
        val r = ride(SimScenario.BOARD_NO_OBD, 200)
        assertEquals(null, r.error)
        assertTrue(r.sink.longestGap(PidCatalog.ID_COOLANT) < 2_000)
        assertNotNull(r.sink.live[PidCatalog.ID_RPM])
        assertTrue("never read is not the same as no codes", r.sink.codes.isEmpty())
    }

    @Test
    fun diagnosisThatStopsAndComesBack() {
        val r = ride(SimScenario.BOARD, 300) { board ->
            delay(60_000)
            board.diagnosisQuiet = true
            delay(60_000)
            board.diagnosisQuiet = false
        }
        assertEquals(null, r.error)
        val coolant = r.sink.times.getValue(PidCatalog.ID_COOLANT)
        assertTrue("the network covers for it", r.sink.longestGap(PidCatalog.ID_COOLANT) < 8_000)
        assertTrue(coolant.last() > 290_000)
        assertTrue("back to the diagnosis", r.sink.times.getValue(PidCatalog.ID_ENGINE_LOAD).last() > 290_000)
    }

    @Test
    fun quietNetwork_takesItsReadingsOffTheScreen() {
        val r = ride(SimScenario.BOARD_NO_OBD, 200) { board ->
            delay(60_000)
            board.networkQuiet = true
        }
        assertTrue("${r.error}", r.error is IOException)
        for (id in listOf(PidCatalog.ID_COOLANT, CcdDecoder.ID_OIL_PRESSURE)) assertFalse(id in r.sink.live)
        assertTrue("ended at ${r.endedAt}", r.endedAt in 70_000..85_000)
    }

    @Test
    fun hungBoard_hidesTheTemperatureThenReconnects() {
        val r = ride(SimScenario.BOARD, 200) { board ->
            delay(60_000)
            board.hung = true
        }
        assertEquals("A placa parou de responder", r.error?.message)
        assertFalse(PidCatalog.ID_COOLANT in r.sink.live)
        assertTrue("ended at ${r.endedAt}", r.endedAt in 66_000..72_000)
    }

    @Test
    fun writeSwitch_isShownAndChangesNothingInWhatTheAppAsks() {
        val r = ride(SimScenario.BOARD, 100) { board ->
            delay(30_000)
            board.writeSwitch = true
        }
        assertEquals(listOf(BoardMode.READ_ONLY, BoardMode.WRITING_ENABLED), modes.toList())
        assertEquals(setOf(0x01, 0x10, 0x11, 0x20, 0x30, 0x31), r.board.received.map { it.first }.toSet())
    }

    @Test
    fun oldProgram_doesNotPassForReadOnly() {
        ride(SimScenario.BOARD, 20) { it.firmware = "0.1.1" }
        assertEquals(listOf(BoardMode.UNKNOWN), modes.toList())
    }

    @Test
    fun boardTakenOverByAComputer_endsTheSessionAtOnce() {
        val r = ride(SimScenario.BOARD, 100) { board ->
            delay(60_000)
            board.fault(0, 5)
        }
        assertTrue("${r.error}", r.error is BoardTakenException)
        assertTrue("ended at ${r.endedAt}", r.endedAt < 65_000)
    }

    @Test
    fun boardGoingToSleep_countsAsAParkedCar() {
        val r = ride(SimScenario.BOARD, 100) { board ->
            delay(60_000)
            board.fault(4, 6)
        }
        assertTrue("${r.error}", r.error is CarSilentException)
    }

    @Test
    fun boardThatNeverAnswers_isAnErrorAndNotAHang() {
        val r = ride(SimScenario.BOARD, 60) { it.hung = true }
        assertEquals("A placa não respondeu ao app", r.error?.message)
        assertThrows(NullPointerException::class.java) { r.sink.info!! }
    }
}

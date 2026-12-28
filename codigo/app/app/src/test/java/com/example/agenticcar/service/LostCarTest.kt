package com.example.agenticcar.service

import com.example.agenticcar.data.ObdConnectionState
import com.example.agenticcar.data.recording.DtcKind
import com.example.agenticcar.data.recording.ObdSessionInfo
import com.example.agenticcar.data.recording.ObdSink
import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.protocol.obd.FreezeFrame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.random.Random

/** The alarms treat a switched-off ignition and a lost reader differently, so the session must tell them apart. */
@OptIn(ExperimentalCoroutinesApi::class)
class LostCarTest {

    private enum class After { CAR_QUIET, CAR_QUIET_THEN_DROP, READER_DEAD, DROP }

    private class Failing(val inner: SimulatedCherokeeLink, val at: Long, val after: After, val clock: () -> Long) : Elm327Link by inner {
        private var gone = false
        override val isConnected get() = !gone
        override suspend fun execute(command: String, timeoutMillis: Long): String {
            val late = clock() - at
            if (late < 0) return inner.execute(command, timeoutMillis)
            if (after == After.DROP || after == After.CAR_QUIET_THEN_DROP && late > 3_000) {
                gone = true
                throw IOException("caiu")
            }
            if (after == After.READER_DEAD) {
                delay(timeoutMillis)
                throw IOException("sem resposta")
            }
            delay(400)
            return if (command.startsWith("AT")) "OK\r\r" else "NO DATA\r\r"
        }
    }

    private class Codes : ObdSink {
        val read = ArrayList<List<String>>()
        override fun onSessionStarted(info: ObdSessionInfo) = Unit
        override fun onReadings(timeMs: Long, readings: List<Reading>) = Unit
        override fun onDtcs(timeMs: Long, kind: DtcKind, codes: List<String>) {
            if (kind == DtcKind.STORED) read += codes
        }
        override fun onFreezeFrame(frame: FreezeFrame?) = Unit
        override fun onSignalsLost(signalIds: Set<Int>) = Unit
    }

    private suspend fun TestScope.lose(after: After, at: Long = 30_000, sink: Codes = Codes()): Pair<ObdSession, Throwable> {
        val link = Failing(SimulatedCherokeeLink(SimScenario.FAULTS, { currentTime }, Random(1)), at, after) { currentTime }
        link.connect("x")
        val session = ObdSession(link, sink, "x", true, { currentTime }, { currentTime })
        return session to runCatching { session.run {} }.exceptionOrNull()!!
    }

    @Test
    fun ignitionOff_isACarGoneQuiet() = runTest {
        val (session, error) = lose(After.CAR_QUIET)
        assertTrue("$error", error is CarSilentException)
        assertTrue(session.carWentQuiet)
    }

    @Test
    fun walkingAwayAfterSwitchingOff_isStillACarGoneQuiet() = runTest {
        assertTrue(lose(After.CAR_QUIET_THEN_DROP).first.carWentQuiet)
    }

    @Test
    fun droppedOrHungReader_isNot() = runTest {
        for (how in listOf(After.DROP, After.READER_DEAD)) {
            val (session, error) = lose(how, currentTime + 30_000)
            assertFalse("$how", session.carWentQuiet)
            assertFalse("$how: $error", error is CarSilentException)
        }
    }

    /** The silence of a switched-off car must not read as "the codes are gone", whenever the check falls. */
    @Test
    fun ignitionOff_neverClearsTheCodes() = runTest {
        for (at in currentTime + 55_000..currentTime + 75_000 step 1_000) {
            val sink = Codes()
            val start = currentTime
            lose(After.CAR_QUIET, start + at, sink)
            assertTrue("$at: ${sink.read}", sink.read.isNotEmpty() && sink.read.none { it.isEmpty() })
        }
    }

    /** A car that says nothing when it has no codes: the count in PID 01 settles it. */
    @Test
    fun silenceAboutCodes_isSettledByTheirCount() = runTest {
        for ((scenario, expected) in listOf(SimScenario.NORMAL to listOf(emptyList<String>()), SimScenario.FAULTS to emptyList())) {
            val car = SimulatedCherokeeLink(scenario, { currentTime }, Random(1))
            val link = object : Elm327Link by car {
                override suspend fun execute(command: String, timeoutMillis: Long) =
                    if (command == "03") "NO DATA\r\r" else car.execute(command, timeoutMillis)
            }
            link.connect("x")
            val sink = Codes()
            withTimeoutOrNull(30_000) { ObdSession(link, sink, "x", true, { currentTime }, { currentTime }).run {} }
            assertEquals("$scenario", expected, sink.read)
        }
    }

    /** Awake while there is something to watch, asleep beside a parked car. */
    @Test
    fun phoneStaysAwakeOnlyWhileWatching() {
        val waiting = ObdConnectionState.Error("O carro não respondeu")
        assertTrue(ObdLoggerService.mustStayAwake(ObdConnectionState.Connected("x"), false, null))
        assertTrue(ObdLoggerService.mustStayAwake(waiting, true, null))
        assertTrue(ObdLoggerService.mustStayAwake(waiting, false, 40.0))
        assertFalse(ObdLoggerService.mustStayAwake(waiting, false, 0.0))
        assertFalse(ObdLoggerService.mustStayAwake(ObdConnectionState.Connecting("x"), false, null))
        assertFalse(ObdLoggerService.mustStayAwake(ObdConnectionState.Disconnected, false, 40.0))
    }

    @Test
    fun triesAreSpacedOutOnlyWhileTheCarIsSilent() {
        assertEquals(listOf(5L, 5L, 5L, 5L, 10L, 20L, 40L, 60L, 60L), (0..8).map { ObdLoggerService.reconnectDelayMillis(it) / 1_000 })
    }
}

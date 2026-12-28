package com.example.agenticcar.revisao

import com.example.agenticcar.alerts.AlertEngine
import com.example.agenticcar.alerts.AlertKind
import com.example.agenticcar.alerts.AlertLevel
import com.example.agenticcar.data.recording.DtcKind
import com.example.agenticcar.data.recording.ObdSessionInfo
import com.example.agenticcar.data.recording.ObdSink
import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.protocol.board.BoardCodec
import com.example.agenticcar.protocol.board.BoardDecoder
import com.example.agenticcar.protocol.obd.FreezeFrame
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.service.Elm327Link
import com.example.agenticcar.service.ObdSession
import com.example.agenticcar.service.SimScenario
import com.example.agenticcar.service.SimulatedCherokeeLink
import com.example.agenticcar.service.board.BoardLink
import com.example.agenticcar.service.board.BoardTransport
import com.example.agenticcar.service.board.SimulatedBoardTransport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class RevisaoConversaTest {
    class Sink : ObdSink {
        val live = HashMap<Int, Double>()
        val times = HashMap<Int, ArrayList<Long>>()
        val codes = ArrayList<Pair<Long, List<String>>>()
        val frames = ArrayList<FreezeFrame?>()
        val lost = ArrayList<Pair<Long, Set<Int>>>()
        val engine = AlertEngine()
        var t = 0L
        override fun onSessionStarted(info: ObdSessionInfo) = engine.onConnected(0)
        override fun onReadings(timeMs: Long, readings: List<Reading>) {
            t = timeMs
            for (r in readings) { live[r.signalId] = r.value; times.getOrPut(r.signalId) { ArrayList() } += timeMs }
            engine.onReadings(timeMs, readings)
        }
        override fun onDtcs(timeMs: Long, kind: DtcKind, codes: List<String>) { if (kind == DtcKind.STORED) this.codes += timeMs to codes }
        override fun onFreezeFrame(frame: FreezeFrame?) { frames += frame }
        override fun onSignalsLost(signalIds: Set<Int>) { lost += t to signalIds; live.keys.removeAll(signalIds) }
        fun worst(id: Int) = times[id].orEmpty().zipWithNext { a, b -> b - a }.maxOrNull() ?: Long.MAX_VALUE
    }

    /** The real parser and session, with an adapter that is slower or loses one answer. */
    private class Changed(val inner: Elm327Link, val extraMs: Long = 0, val answer: (String) -> String? = { null }) : Elm327Link by inner {
        override suspend fun execute(command: String, timeoutMillis: Long): String {
            delay(extraMs)
            val real = inner.execute(command, timeoutMillis)
            return answer(command) ?: real
        }
    }

    private suspend fun TestScope.follow(link: Elm327Link, sink: Sink, seconds: Int): Throwable? {
        return runCatching { link.connect("x"); withTimeoutOrNull(seconds * 1_000L) { ObdSession(link, sink, "x", true, { currentTime }, { currentTime }).run {} } }.exceptionOrNull()
    }

    @Test fun controle_leitorComum_10min() = runTest {
        val s = Sink()
        assertEquals(null, follow(SimulatedCherokeeLink(SimScenario.NORMAL, { currentTime }, Random(1)), s, 600))
        assertTrue("água a cada ${s.worst(PidCatalog.ID_COOLANT)} ms", s.worst(PidCatalog.ID_COOLANT) < 10_000)
        assertTrue(s.engine.active.isEmpty())
    }

    /** One lost answer to mode 03 is read as "the car has no codes". */
    @Test fun c1_umaRespostaPerdidaNaoApagaOsCodigos() = runTest {
        val s = Sink()
        var asked = 0
        val link = Changed(SimulatedCherokeeLink(SimScenario.FAULTS, { currentTime }, Random(1))) { if (it == "03" && ++asked == 2) "NO DATA\r\r" else null }
        follow(link, s, 200)
        assertTrue("${s.codes}", s.codes.first().second.isNotEmpty())
        assertTrue("códigos lidos: ${s.codes}; quadros: ${s.frames.map { it?.code }}", s.codes.none { it.second.isEmpty() })
    }

    /** The same through the board, where CAR_SILENT is a known, different answer. */
    @Test fun c2_carroCaladoNaPlacaNaoViraSemCodigos() = runTest {
        val board = SimulatedBoardTransport(SimScenario.BOARD, { currentTime }, Random(1))
        val link = BoardLink(board) { currentTime }
        link.connect("x"); link.execute("0100")
        board.diagnosisQuiet = true
        val answer = link.execute("03")
        assertFalse("resposta '$answer' é aceita como 'nenhum código'", com.example.agenticcar.protocol.obd.Elm327Parser.answersDtcs(answer, 0x43))
        link.close()
    }

    private fun gaps(extra: Long): Sink {
        lateinit var s: Sink
        runTest { s = Sink(); follow(Changed(SimulatedCherokeeLink(SimScenario.NORMAL, { currentTime }, Random(1)), extra), s, 600) }
        println("REV atraso ${150 + extra} ms: vel ${s.worst(PidCatalog.ID_SPEED)} rpm ${s.worst(PidCatalog.ID_RPM)} agua ${s.worst(PidCatalog.ID_COOLANT)} volts ${s.worst(PidCatalog.ADAPTER_VOLTAGE_ID)}" +
            " | vel>5s: ${s.times.getValue(PidCatalog.ID_SPEED).zipWithNext { a, b -> b - a }.let { g -> g.filter { it > 5_000 }.sum() * 100 / g.sum() }}% agua>10s: ${s.times.getValue(PidCatalog.ID_COOLANT).zipWithNext { a, b -> b - a }.count { it > 10_000 }}" +
            " alarmes ${s.engine.active}")
        return s
    }
    @Test fun d1_leitorLento_velocidadeDentroDe5s() {
        val r = listOf(0L, 100L, 200L, 250L, 300L, 350L, 450L, 650L).associateWith { gaps(it) }
        assertTrue(r.filterKeys { it <= 350 }.all { it.value.worst(PidCatalog.ID_SPEED) <= 5_000 })
    }

    /** When only the network is left and it goes quiet, everything it gave must leave the screen, not only its own signals. */
    @Test fun e1_redeCalada_rotacaoEVelocidadeSaemDaTela() = runTest {
        val s = Sink(); val board = SimulatedBoardTransport(SimScenario.BOARD_NO_OBD, { currentTime }, Random(1)); val link = BoardLink(board) { currentTime }
        val job = launch { delay(60_000); board.networkQuiet = true }
        follow(link, s, 66); job.cancel(); link.close()
        val stuck = listOf(PidCatalog.ID_RPM, PidCatalog.ID_SPEED, PidCatalog.ID_INTAKE_MAP).filter { it in s.live }
        assertTrue("ainda na tela 6 s depois: ${stuck.map { "%02X".format(it) }}", stuck.isEmpty())
    }

    /** Bytes from the board damaged, repeated, dropped and with false starts. Nothing may crash nor become a wild reading. */
    private class Noisy(val inner: BoardTransport, val random: Random, val scope: TestScope) : BoardTransport by inner {
        val out = Channel<ByteArray>(Channel.UNLIMITED)
        override val incoming get() = out
        override suspend fun connect(address: String): String {
            val n = inner.connect(address)
            scope.launch {
                for (c in inner.incoming) {
                    val b = c.copyOf()
                    when (random.nextInt(60)) {
                        0 -> b[random.nextInt(b.size)] = random.nextInt().toByte()
                        1 -> continue
                        2 -> { out.trySend(b); out.trySend(b); continue }
                        3 -> out.trySend(byteArrayOf(0xAA.toByte(), 0x55, 1, 0x41, 0, 0, 0xFF.toByte(), 1))
                    }
                    out.trySend(b)
                }
                out.close()
            }
            return n
        }
    }
    @Test fun controle_bytesEstragados_naoTravamNemInventamLeitura() {
        var readings = 0; val errors = ArrayList<String>()
        for (seed in 1..12) runTest {
            val s = Sink(); val link = BoardLink(Noisy(SimulatedBoardTransport(SimScenario.BOARD, { currentTime }, Random(seed)), Random(seed + 100), this)) { currentTime }
            val e = follow(link, s, 200); link.close()
            if (e != null) { assertTrue("$e", e is IOException); errors += "$seed: ${e.message} em ${s.t}" }
            readings += s.times.values.sumOf { it.size }
            s.live[PidCatalog.ID_COOLANT]?.let { assertTrue("água $it", it in 60.0..105.0) }
            s.live[PidCatalog.ID_RPM]?.let { assertTrue("rpm $it", it in 0.0..3_500.0) }
            assertTrue("${s.engine.active}", s.engine.active.none { it.kind == AlertKind.OVERHEAT })
        }
        println("REV ruído: $readings leituras; quedas: $errors")
        assertTrue(readings > 1_000)
    }

    /** A false start that promises 511 bytes swallows whatever comes next, heartbeats included. */
    @Test fun f1_inicioFalso_naoSeguraOsProximosQuadros() {
        val d = BoardDecoder()
        d.feed(byteArrayOf(0xAA.toByte(), 0x55, 1, 0x41, 0, 0, 0xFF.toByte(), 1))
        var held = 0
        while (d.feed(BoardCodec.encode(0x40, held, IntArray(24))).isEmpty()) held++
        println("REV início falso: $held avisos de 1 s presos")
        assertTrue("$held avisos seguidos presos", held <= 1)
    }

    /** CCD notices are stamped by the board; a burst that waited in the queue must not count as fresh. */
    @Test fun g1_mensagemAtrasada_naoPassaPorAtual() = runTest {
        val pieces = Channel<ByteArray>(Channel.UNLIMITED)
        val transport = object : BoardTransport {
            override var isConnected = true
            override val incoming get() = pieces
            override suspend fun connect(address: String) = "x"
            override suspend fun write(bytes: ByteArray) {
                for (f in BoardDecoder().feed(bytes)) {
                    val a = if (f.type == 1) intArrayOf(0, 1, 1, 0x29, 0, 0, 0, 0x30, 0, 0x30, 0) else intArrayOf(0)
                    pieces.trySend(BoardCodec.encode(f.type or 0x80, f.seq, a))
                }
            }
            override fun close() { isConnected = false; pieces.close() }
        }
        fun le(v: Long) = IntArray(4) { (v shr (8 * it) and 0xFF).toInt() }
        val link = BoardLink(transport) { currentTime }
        link.connect("x")
        // The board's clock says 60 s, then sends a temperature it heard at 40 s.
        pieces.trySend(BoardCodec.encode(0x40, 0, le(60_000) + intArrayOf(0xFC, 0x35, 1, 2) + IntArray(16)))
        pieces.trySend(BoardCodec.encode(0x41, 1, le(40_000) + intArrayOf(0) + intArrayOf(0x8C, 98 + 128, 163).let { it + (it.sum() and 0xFF) }))
        delay(100)
        val got = link.busEvents.tryReceive().getOrNull()
        link.close()
        assertEquals("leitura de 20 s atrás entregue como atual", null, got)
    }
}

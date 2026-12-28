package com.example.agenticcar.bot

import android.app.Application
import android.content.Context
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.agenticcar.AppParts
import com.example.agenticcar.data.db.TripEntity
import com.example.agenticcar.protocol.board.BoardCodec
import com.example.agenticcar.protocol.board.BoardDecoder
import com.example.agenticcar.protocol.board.BoardHello
import com.example.agenticcar.protocol.board.BoardProgram
import com.example.agenticcar.protocol.board.Heartbeat
import com.example.agenticcar.protocol.board.StoredTrips
import com.example.agenticcar.protocol.board.TripPage
import com.example.agenticcar.protocol.ccd.CcdDecoder
import com.example.agenticcar.protocol.obd.Elm327Parser
import com.example.agenticcar.protocol.obd.FreezeFrame
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.protocol.sci.ModuleReading
import com.example.agenticcar.protocol.sci.SciQuery
import com.example.agenticcar.service.Elm327Link
import com.example.agenticcar.service.ObdSession
import com.example.agenticcar.service.SimScenario
import com.example.agenticcar.service.SimulatedCherokeeLink
import com.example.agenticcar.service.board.BoardLink
import com.example.agenticcar.service.board.BoardTransport
import com.example.agenticcar.service.board.BoardUpdateState
import com.example.agenticcar.service.board.BoardUpdater
import com.example.agenticcar.service.board.SimulatedBoardTransport
import com.example.agenticcar.service.board.SimulatedProgram
import com.example.agenticcar.service.board.SimulatedTrips
import com.example.agenticcar.text.Language
import com.example.agenticcar.text.Texts
import com.example.agenticcar.text.UnitSystem
import com.example.agenticcar.text.Units
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.io.IOException
import kotlin.random.Random

/** How long each robot looks for trouble; the environment variable BOT_SECONDS makes the hunt longer. */
internal val botMillis: Long get() = (System.getenv("BOT_SECONDS")?.toLongOrNull() ?: 5L) * 1_000

/** A fixed start keeps the everyday run repeatable; BOT_SEED tries another path. */
internal val botSeed: Int get() = System.getenv("BOT_SEED")?.toIntOrNull() ?: 1998

internal fun Random.bytes(max: Int) = IntArray(nextInt(max + 1)) { nextInt(256) }

/** Runs [step] with one seed after another, and names the seed that broke. */
internal inline fun hunt(name: String, millis: Long = botMillis, step: (Random) -> Unit) {
    val end = System.currentTimeMillis() + millis
    var seed = botSeed
    var rounds = 0
    while (rounds < 3 || System.currentTimeMillis() < end) {
        try {
            step(Random(seed))
        } catch (e: Throwable) {
            throw AssertionError("$name, seed $seed", e)
        }
        seed++
        rounds++
    }
    println("BOT $name: $rounds rounds")
}

/** Robots in the place of the reader, the board and the car, answering anything at any moment. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "pt-rBR-w360dp-h780dp-xxhdpi")
class BotSessionTest {
    private val app: Context = ApplicationProvider.getApplicationContext<Application>()
    private val parts by lazy { EntryPointAccessors.fromApplication(app, AppParts::class.java) }

    @Before
    fun fresh() {
        Texts.language = Language.PORTUGUESE
        Units.system = UnitSystem.METRIC
        Units.country = "BR"
        val cache = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null)
        (cache as MutableMap<*, *>).clear()
        ShadowLog.reset()
    }

    /** A cheap ELM327 on a bad day. */
    private class BadReader(val inner: SimulatedCherokeeLink, val r: Random, val clock: () -> Long) : Elm327Link by inner {
        private val evil = r.nextInt(1, 40)
        private var gone = false
        private var last = ""
        override val isConnected get() = !gone && inner.isConnected
        override suspend fun execute(command: String, timeoutMillis: Long): String {
            if (gone) throw IOException("caiu")
            val good = inner.execute(command, timeoutMillis)
            val previous = last
            last = good
            if (r.nextInt(100) >= evil) return good
            return when (r.nextInt(12)) {
                0 -> { delay(timeoutMillis); throw IOException("sem resposta") }
                1 -> good.take(r.nextInt(good.length + 1))
                2 -> good.map { if (r.nextInt(8) == 0) "0123456789ABCDEF:> ?\r."[r.nextInt(22)] else it }.joinToString("")
                3 -> previous
                4 -> listOf("NO DATA", "?", "BUFFER FULL", "CAN ERROR", "<RX ERROR", "BUS INIT: ...ERROR", "STOPPED", "LV RESET", "", "\u0000\u0000", "ELM327 v1.5\r").random(r) + "\r"
                5 -> r.bytes(300).joinToString("") { it.toChar().toString() }
                6 -> { if (r.nextInt(40) == 0) gone = true; good }
                7 -> "00" + r.nextInt(16).toString(16).uppercase() + "\r" + (0..r.nextInt(20)).joinToString("\r") { "${(it % 16).toString(16)}:" + hex(r.bytes(7)) }
                // A whole answer to the right question, with any value inside: the car gone mad.
                else -> if (command.startsWith("AT")) "${r.nextInt(100)}.${r.nextInt(100)}V\r" else {
                    val ask = command.filterNot { it.isWhitespace() }.chunked(2).mapNotNull { it.toIntOrNull(16) }
                    val length = ask.getOrNull(1)?.let { PidCatalog.pids[it]?.dataBytes } ?: r.nextInt(8)
                    val fill = r.nextInt(3)
                    hex(intArrayOf((ask.firstOrNull() ?: 0) + 0x40) + ask.drop(1).toIntArray() + IntArray(length) { if (fill == 0) 0xFF else if (fill == 1) 0 else r.nextInt(256) }) + "\r"
                }
            }
        }
        private fun hex(b: IntArray) = b.joinToString("") { "%02X".format(it and 0xFF) }
    }

    /** Between the app and the board: loses, spoils, repeats and cuts, or puts mad values inside healthy frames. */
    private class BadAir(val inner: SimulatedBoardTransport, val r: Random, val evil: Int = r.nextInt(1, 30)) : BoardTransport by inner {
        private val out = Channel<ByteArray>(Channel.UNLIMITED)
        override val incoming get() = out
        private val decoder = BoardDecoder()
        suspend fun carry() {
            for (piece in inner.incoming) for (frame in decoder.feed(piece)) {
                var bytes = BoardCodec.encode(frame.type, frame.seq, frame.data)
                if (r.nextInt(100) < evil) when (r.nextInt(8)) {
                    0 -> continue
                    1 -> bytes = bytes.copyOf(r.nextInt(bytes.size))
                    2 -> bytes[r.nextInt(bytes.size)] = r.nextInt().toByte()
                    3 -> out.trySend(bytes)
                    4 -> out.trySend(r.bytes(80).map { it.toByte() }.toByteArray())
                    5 -> bytes = BoardCodec.encode(frame.type, frame.seq, IntArray(r.nextInt(frame.data.size + 1)) { frame.data[it] })
                    6 -> bytes = BoardCodec.encode(frame.type, frame.seq, frame.data.copyOf().also { d -> if (d.isNotEmpty()) repeat(1 + r.nextInt(4)) { d[r.nextInt(d.size)] = r.nextInt(256) } })
                    else -> if (frame.type == 0x41 && frame.data.size > 6) {
                        val id = CcdDecoder.ids.random(r)
                        val body = intArrayOf(id) + IntArray(r.nextInt(1, 6)) { listOf(0, 0xFF, r.nextInt(256)).random(r) }
                        bytes = BoardCodec.encode(frame.type, frame.seq, frame.data.copyOf(5) + body + (body.sum() and 0xFF))
                    } else if (r.nextInt(60) == 0) inner.close()
                }
                out.trySend(bytes)
            }
            out.close()
        }
    }

    private val invented = Regex("""NaN|Infinity|\bnull\b|-?∞|\{\d\}|%[sd]\b|%\.\d""")

    /** Everything that the app makes out of a trip has to come out, and without nonsense in it. */
    private suspend fun judge(trip: TripEntity) {
        val t = trip.toString()
        assertFalse(t, "NaN" in t || "Infinity" in t)
        assertTrue(t, trip.distanceKm >= 0 && (trip.fuelUsedL ?: 0.0) >= 0 && trip.idleSeconds >= 0 && trip.movingSeconds >= 0)
        assertTrue(t, trip.endedAt == null || trip.endedAt!! >= trip.id)
        for (language in Language.entries) {
            Texts.language = language
            Units.system = if (language == Language.PORTUGUESE) UnitSystem.METRIC else UnitSystem.IMPERIAL
            val report = parts.checkup().check(trip)
            val text = parts.checkup().text(trip, report)
            assertNull(text, invented.find(text))
            assertNull(report.toString(), Regex("NaN|Infinity").find(report.toString()))
        }
        Texts.language = Language.PORTUGUESE
        Units.system = UnitSystem.METRIC
        parts.exporter().trip(trip)
        val csv = File(app.cacheDir, "exports").listFiles()!!.single().readText()
        assertNull(csv.take(2_000), invented.find(csv))
        val columns = csv.lineSequence().first().count { it == ';' }
        assertTrue(csv.lineSequence().filter { it.isNotEmpty() }.all { line -> line.count { it == ';' } == columns })
    }

    private suspend fun waitWriter(known: Set<Long>): List<TripEntity> {
        withTimeout(20_000) {
            do delay(200) while (parts.dao().recentTrips(50).any { it.endedAt == null })
        }
        ShadowLog.getLogsForTag("TelemetryWriter").orEmpty().firstOrNull()?.let { throw AssertionError(it.msg, it.throwable) }
        return parts.dao().recentTrips(50).filter { it.id !in known }
    }

    private fun drive(name: String, share: Double, connect: suspend kotlinx.coroutines.test.TestScope.(Random) -> Elm327Link) {
        var trips = 0
        var base = System.currentTimeMillis() - 300L * 86_400_000
        hunt(name, (botMillis * share).toLong()) { r ->
            val known = runBlocking { parts.dao().recentTrips(50).map { it.id }.toSet() }
            val minutes = r.nextInt(1, 25)
            val begin = base
            var ended = 0L
            runTest(timeout = kotlin.time.Duration.parse("120s")) {
                val link = connect(r)
                try {
                    withTimeout(minutes * 60_000L) {
                        link.connect("x")
                        ObdSession(link, parts.recorder(), "robô", false, { currentTime }, { begin + currentTime }).run {}
                    }
                } catch (_: IOException) {
                } catch (_: TimeoutCancellationException) {
                }
                link.close()
                ended = currentTime
            }
            parts.recorder().onDisconnected(begin + ended)
            base += ended + 3_600_000
            runBlocking {
                // The writer gathers for a second of real time; judging one drive in three keeps the hunt moving.
                val new = waitWriter(known)
                new.forEach { judge(it) }
                trips += new.size
            }
        }
        println("BOT $name: $trips trips judged")
        assertTrue("some drives become trips", trips > 0)
    }

    @Test
    fun badReader() = drive("bad reader", 1.0) { r -> BadReader(SimulatedCherokeeLink(SimScenario.entries.filterNot { it.board }.random(r), { currentTime }, r), r) { currentTime } }

    @Test
    fun badBoard() = drive("bad board", 1.0) { r ->
        val scenario = SimScenario.entries.filter { it.board }.random(r)
        val board = SimulatedBoardTransport(scenario, { currentTime }, r, trips = null)
        val air = BadAir(board, r)
        backgroundScope.launch { air.carry() }
        backgroundScope.launch {
            while (true) {
                delay(r.nextLong(5_000, 60_000))
                when (r.nextInt(7)) {
                    0 -> board.hung = !board.hung
                    1 -> board.networkQuiet = !board.networkQuiet
                    2 -> board.diagnosisQuiet = !board.diagnosisQuiet
                    3 -> board.moduleQuiet = !board.moduleQuiet
                    4 -> board.writeSwitch = !board.writeSwitch
                    5 -> board.fault(r.nextInt(6), r.nextInt(8))
                    6 -> board.hung = false
                }
            }
        }
        BoardLink(air, rawSink = if (r.nextBoolean()) null else com.example.agenticcar.service.board.RawBusSink { _, _, _ -> }, clock = { currentTime })
    }

    /** Trips kept by the board, brought over a link that spoils one frame in so many. */
    @Test
    fun spoiledStoredTrips() {
        val sample = runBlocking { SimulatedTrips.sample() }
        hunt("stored trips") { r ->
            val known = runBlocking { parts.dao().recentTrips(50).map { it.id }.toSet() }
            app.getSharedPreferences("board_trips", Context.MODE_PRIVATE).edit().clear().commit()
            runTest(timeout = kotlin.time.Duration.parse("120s")) {
                repeat(3) {
                    val board = SimulatedBoardTransport(SimScenario.BOARD, { currentTime }, r, trips = sample)
                    val air = BadAir(board, r)
                    val carrying = launch { air.carry() }
                    val link = BoardLink(air, clock = { currentTime })
                    try {
                        link.connect("x")
                        withTimeout(900_000) { parts.importer().bring(link, simulated = false) }
                    } catch (_: IOException) {
                    }
                    link.close()
                    carrying.cancel()
                }
            }
            runBlocking { waitWriter(known).forEach { judge(it) } }
        }
    }

    /** Whatever happens on the way, the board ends with a whole program and the app knows which. */
    @Test
    fun updateOverABadLink() {
        val file = File("src/main/assets/placa/leitor-xj.bin").readBytes()
        val ends = HashMap<String, Int>()
        hunt("board update") { r ->
            val program = SimulatedProgram("0.1.6")
            val updater = BoardUpdater { file }
            runTest(timeout = kotlin.time.Duration.parse("120s")) {
                val evil = r.nextInt(0, 6)
                val driving = launch {
                    updater.run(SimScenario.BOARD.address) {
                        val board = SimulatedBoardTransport(SimScenario.BOARD, { currentTime }, r, program = program)
                        val air = BadAir(board, r, evil)
                        backgroundScope.launch { air.carry() }
                        BoardLink(air, clock = { currentTime })
                    }
                }
                if (r.nextInt(3) == 0) {
                    delay(r.nextLong(1, 60_000))
                    driving.cancel()
                }
                driving.join()
            }
            val state = updater.state.value
            ends.merge(state::class.simpleName!!, 1, Int::plus)
            assertTrue("$state, ${program.version}", program.version in setOf("0.1.6", "0.1.7"))
            assertFalse("$state", state is BoardUpdateState.Sending || state is BoardUpdateState.Checking)
            if (state is BoardUpdateState.Done) assertTrue("$state, ${program.version}", program.version == "0.1.7" && state.version == "0.1.7")
        }
        println("BOT board update: $ends")
    }

    /** The parsers alone, by the hundred thousand: nothing that comes from outside may break them. */
    @Test
    fun parsers() = hunt("parsers") { r ->
        repeat(2_000) {
            val alphabet = "0123456789ABCDEF :.>?\r\nNODATAV" + if (r.nextInt(5) == 0) "gÿ\u0000é" else ""
            val text = String(CharArray(r.nextInt(120)) { alphabet[r.nextInt(alphabet.length)] })
            val b = r.bytes(60)
            Elm327Parser.messages(text)
            val pids = List(r.nextInt(1, 6)) { r.nextInt(256) }
            for ((pid, data) in Elm327Parser.mode01(text, pids)) PidCatalog.pids[pid]?.decode(data)
            Elm327Parser.supportedPids(text, 0)
            for (mode in listOf(0x43, 0x47, 0x4A)) { Elm327Parser.dtcs(text, mode); Elm327Parser.answersDtcs(text, mode) }
            Elm327Parser.vin(text); Elm327Parser.parseVoltage(text); Elm327Parser.freezeFrame(text, pids[0])
            FreezeFrame.decode(text)
            ModuleReading.decode(text).encode()
            for (def in PidCatalog.pids.values) for (v in def.decode(IntArray(def.dataBytes) { r.nextInt(256) })) assertTrue("${def.signals}", v == null || v.isFinite())
            BoardHello.parse(b); Heartbeat.parse(b); StoredTrips.parse(b); TripPage.parse(b)
            val page = IntArray(256) { r.nextInt(256) }.also { it[0] = 0x56; it[1] = r.nextInt(235) }
            val crc = BoardCodec.crc16(page, 0, 254); page[254] = crc and 0xFF; page[255] = crc shr 8
            TripPage.parse(page)!!.messages.forEach { CcdDecoder.decode(it.message) }
            CcdDecoder.decode(b)
            SciQuery.codeList(0x10, b); SciQuery.pending(b); SciQuery.figure(5, b)
            BoardProgram.parse(ByteArray(r.nextInt(400)) { r.nextInt().toByte() })
            val decoder = BoardDecoder()
            val good = BoardCodec.encode(r.nextInt(256), r.nextInt(65536), b)
            val noise = ByteArray(r.nextInt(50)) { if (r.nextInt(6) == 0) 0xAA.toByte() else r.nextInt().toByte() }
            (noise + good).toList().chunked(r.nextInt(1, 20)).forEach { decoder.feed(it.toByteArray()) }
        }
    }
}

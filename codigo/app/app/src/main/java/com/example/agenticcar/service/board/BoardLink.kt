package com.example.agenticcar.service.board

import com.example.agenticcar.text.tr
import com.example.agenticcar.data.BoardMode
import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.data.recording.SpikeFilter
import com.example.agenticcar.protocol.board.BoardCodec
import com.example.agenticcar.protocol.board.BoardDecoder
import com.example.agenticcar.protocol.board.BoardFrame
import com.example.agenticcar.protocol.board.BoardHello
import com.example.agenticcar.protocol.board.BoardNotice
import com.example.agenticcar.protocol.board.BoardProgram
import com.example.agenticcar.protocol.board.BoardRequest
import com.example.agenticcar.protocol.board.BoardResult
import com.example.agenticcar.protocol.board.CcdState
import com.example.agenticcar.protocol.board.Heartbeat
import com.example.agenticcar.protocol.board.StoredTrips
import com.example.agenticcar.protocol.board.TripPage
import com.example.agenticcar.protocol.board.number
import com.example.agenticcar.protocol.ccd.CcdDecoder
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.protocol.sci.ModuleReading
import com.example.agenticcar.protocol.sci.ModuleValues
import com.example.agenticcar.protocol.sci.SciQuery
import com.example.agenticcar.service.BoardTakenException
import com.example.agenticcar.service.BusEvent
import com.example.agenticcar.service.BusSource
import com.example.agenticcar.service.CarSilentException
import com.example.agenticcar.service.Elm327Link
import com.example.agenticcar.service.ModuleSource
import com.example.agenticcar.service.TripSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale

/**
 * Our own reader board (protocol version 1), seen by the app as one more ELM327: each command becomes a
 * request to the board and the answer is written the way an ELM327 would print it. The polling, the code
 * reading and the alarms are therefore the same code for both readers. What only the board can do, hearing
 * the CCD network and asking the engine module on Chrysler's own line, comes through [busEvents] and [readModule].
 *
 * It only reads. Any OBD mode outside [READ_MODES] is refused here, before it reaches the board.
 */
class BoardLink(
    private val transport: BoardTransport,
    private val onMode: (BoardMode) -> Unit = {},
    /** Gets every message of the network as it came. With it the board sends all of them, not only the known ones. */
    private val rawSink: RawBusSink? = null,
    private val onHello: (BoardHello) -> Unit = {},
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) : Elm327Link, BusSource, ModuleSource, TripSource {

    private class Pending(val type: Int, val seq: Int, val answer: CompletableDeferred<IntArray>)

    private val events = Channel<BusEvent>(Channel.UNLIMITED)
    override val busEvents get() = events

    private val lock = Mutex()
    private var scope: CoroutineScope? = null
    private var hello: BoardHello? = null

    /** Who answered, once connected. */
    val board: BoardHello? get() = hello

    private var seq = 0

    @Volatile private var pending: Pending? = null
    @Volatile private var failure: IOException? = null
    @Volatile private var obdOpen = false
    @Volatile private var heartbeat: Heartbeat? = null
    @Volatile private var heartbeatAt = 0L
    @Volatile private var configuredAt = 0L
    @Volatile private var updating = false

    private val spikes = SpikeFilter(SpikeFilter.BUS_RULES)
    private val lastPassed = HashMap<Int, Long>()

    override val isConnected: Boolean get() = transport.isConnected && failure == null

    override val busAlive: Boolean
        get() = isConnected && heartbeatFresh() && heartbeat?.ccd == CcdState.ALIVE

    private fun heartbeatFresh() = heartbeat != null && clock() - heartbeatAt < HEARTBEAT_FRESH_MS

    override suspend fun connect(address: String): String {
        val name = transport.connect(address)
        // Same dispatcher as the caller, so tests run in virtual time; its own job, ended by close().
        val own = CoroutineScope(currentCoroutineContext().minusKey(Job) + SupervisorJob())
        scope = own
        own.launch { listen() }

        val answer = request(BoardRequest.HELLO, intArrayOf(BoardCodec.VERSION), attempts = 3)
        val board = answer?.takeIf { it.first() == BoardResult.OK }?.let(BoardHello::parse)
            ?: throw IOException(tr("A placa não respondeu ao app"))
        if (board.version != BoardCodec.VERSION) throw IOException(tr("A placa usa uma versão de comunicação que este app não conhece. Atualize o app."))
        hello = board
        onHello(board)
        heartbeatAt = clock()
        if (board.can(BoardHello.CCD)) listenToCcd()
        own.launch {
            try {
                watch()
            } catch (e: IOException) {
                fail(e)
            }
        }
        return name
    }

    private suspend fun listenToCcd() {
        configuredAt = clock()
        request(BoardRequest.CCD_FILTER, if (rawSink == null) CcdDecoder.ids.toIntArray() else intArrayOf())
        request(BoardRequest.CCD_CONFIG, intArrayOf(1))
    }

    // region what the app asks, in ELM327 words

    /** The board needs none of the adapter set-up commands. */
    override suspend fun initialize() = Unit

    override suspend fun execute(command: String, timeoutMillis: Long): String {
        if (!isConnected) throw failure ?: IOException(tr("Placa desconectada"))
        val cmd = command.uppercase().filterNot { it.isWhitespace() }
        return when {
            cmd == "ATI" -> "XJ-Leitor ${hello?.firmware.orEmpty()}"
            cmd == "ATDPN" -> "3"
            cmd == "ATRV" -> voltage()
            cmd.startsWith("AT") -> "OK"
            else -> obd(cmd.chunked(2).map { it.toInt(16) }.toIntArray(), timeoutMillis)
        }
    }

    private fun voltage(): String {
        val beat = heartbeat
        if (beat == null || !heartbeatFresh() || hello?.can(BoardHello.BATTERY) != true) return NO_DATA
        return "%.2fV".format(Locale.ROOT, beat.batteryV)
    }

    private suspend fun obd(bytes: IntArray, timeoutMillis: Long): String {
        require(bytes.first() in READ_MODES) { tr("O app não envia o modo %02X").format(bytes.first()) }
        if (hello?.can(BoardHello.OBD) != true) return UNABLE
        repeat(2) {
            if (!obdOpen) {
                val opened = request(BoardRequest.OBD_OPEN, intArrayOf(OBD_ADDRESS), OPEN_TIMEOUT_MS, attempts = 1)
                    ?: throw IOException(tr("A placa não respondeu a tempo"))
                if (opened.first() != BoardResult.OK) return UNABLE
                obdOpen = true
            }
            val wait = timeoutMillis.coerceAtMost(MAX_CAR_WAIT_MS).toInt()
            // One attempt per call: the poll loop asks again by itself.
            val answer = request(
                BoardRequest.OBD_REQUEST, intArrayOf(wait and 0xFF, wait shr 8) + bytes, wait + ANSWER_TIMEOUT_MS, attempts = 1,
            ) ?: throw IOException(tr("A placa não respondeu a tempo"))
            when (answer.first()) {
                BoardResult.OK -> return elmText(answer)
                // An ELM327 prints NO DATA both for "no codes" and for silence. The board knows which it was,
                // and silence must not be read as a car without faults.
                BoardResult.CAR_SILENT -> return if (bytes.first() in CODE_MODES) "DATA ERROR" else NO_DATA
                // The session lapsed; open it again and repeat once.
                BoardResult.OBD_NOT_OPEN -> obdOpen = false
                BoardResult.UNSUPPORTED -> return UNABLE
                BoardResult.LOW_VOLTAGE -> return "LV RESET"
                else -> return "DATA ERROR"
            }
        }
        return UNABLE
    }

    /** Each `size, message` of the answer as one line of hex, without the 3-byte header and the sum. */
    private fun elmText(answer: IntArray): String {
        val lines = ArrayList<String>()
        var i = 1
        while (i < answer.size) {
            val end = i + 1 + answer[i]
            if (answer[i] == 0 || end > answer.size) break
            val message = answer.copyOfRange(i + 1, end)
            if (message.size > OBD_HEADER + 1 && CcdDecoder.sumMatches(message)) {
                lines += message.toList().subList(OBD_HEADER, message.size - 1).joinToString("") { "%02X".format(it) }
            }
            i = end
        }
        // Something came but none of it was whole: not the same as a car with nothing to say.
        return if (lines.isEmpty()) "DATA ERROR" else lines.joinToString("\r")
    }

    // endregion

    // region Chrysler's own line

    /**
     * The line shares a wire with the standard diagnosis, so that session ends first and opens again by itself
     * at the next request. The first question decides: a silent module is not asked the other twenty.
     */
    override suspend fun readModule(): ModuleReading? {
        if (hello?.can(BoardHello.SCI_ENGINE) != true) return null
        if (obdOpen) {
            request(BoardRequest.OBD_CLOSE, intArrayOf())
            obdOpen = false
        }
        val values = HashMap<Int, Int>()
        var quiet = 0
        for (figure in ModuleValues.all) {
            val raw = sci(SciQuery.figure(figure.id), FIGURE_SIZE)?.let { SciQuery.figure(figure.id, it) }
            if (raw != null) {
                values[figure.id] = raw
                quiet = 0
            } else if (++quiet >= MAX_QUIET) {
                break
            }
        }
        if (values.isEmpty()) return null
        return ModuleReading(
            stored = sci(SciQuery.STORED, LIST_SIZE)?.let { SciQuery.codeList(SciQuery.STORED[0], it) },
            pending = sci(SciQuery.PENDING, FIGURE_SIZE)?.let(SciQuery::pending),
            oneTrip = sci(SciQuery.ONE_TRIP, LIST_SIZE)?.let { SciQuery.codeList(SciQuery.ONE_TRIP[0], it) },
            values = values,
        )
    }

    /** What the module sent, its echo included, or null when it was silent or the answer was spoiled. */
    private suspend fun sci(bytes: IntArray, maxSize: Int): IntArray? {
        fun le(v: Int) = intArrayOf(v and 0xFF, v shr 8)
        val head = intArrayOf(SCI_ENGINE_MODULE, SCI_WIRING_A, SCI_7812_BAUD, SCI_WAIT_ECHO) + le(SCI_TOTAL_MS) + le(maxSize) + le(SCI_GAP_MS)
        val answer = request(BoardRequest.SCI_REQUEST, head + bytes, SCI_TOTAL_MS + ANSWER_TIMEOUT_MS, attempts = 1) ?: return null
        if (answer.first() != BoardResult.OK || answer.size <= SCI_ANSWER_HEAD) return null
        return answer.copyOfRange(SCI_ANSWER_HEAD, answer.size)
    }

    // endregion

    // region trips recorded by the board alone

    override val recorderSerial: String? get() = hello?.takeIf { it.can(BoardHello.TRIPS) }?.serial

    override suspend fun storedTrips(from: Long): StoredTrips? = ask(BoardRequest.TRIP_LIST, from)?.let(StoredTrips::parse)

    override suspend fun tripPage(number: Long): TripPage? =
        ask(BoardRequest.TRIP_PAGE, number)?.let { TripPage.parse(it.copyOfRange(1, it.size)) }?.takeIf { it.number == number }

    private suspend fun ask(kind: BoardRequest, number: Long): IntArray? {
        val answer = request(kind, IntArray(4) { (number shr 8 * it and 0xFF).toInt() }) ?: throw IOException(tr("A placa não respondeu a tempo"))
        return answer.takeIf { it.first() == BoardResult.OK }
    }

    // endregion

    // region the board's own program

    /**
     * Sends [program] whole. On return the board has checked it and is about to restart, or went quiet at the
     * very end; either way only its version after the restart tells what it runs.
     */
    suspend fun update(program: BoardProgram, onProgress: (Int) -> Unit) {
        updating = true
        try {
            val size = program.bytes.size
            allowed(request(BoardRequest.UPDATE_START, le4(size), UPDATE_LONG_MS, attempts = 1))
            var sent = 0
            var stuck = 0
            while (sent < size) {
                val end = (sent + UPDATE_BLOCK_SIZE).coerceAtMost(size)
                val block = IntArray(end - sent) { program.bytes[sent + it].toInt() and 0xFF }
                val answer = request(BoardRequest.UPDATE_BLOCK, le4(sent) + block, UPDATE_BLOCK_MS, attempts = 4)
                // After a lost answer the board says where it really is.
                val next = answer?.takeIf { it.size >= 5 }?.number(1, 4)?.toInt()
                if (answer?.first() == BoardResult.INVALID && next != null && next in 1..size && ++stuck <= MAX_UPDATE_JUMPS) {
                    sent = next
                    continue
                }
                allowed(answer)
                sent = end
                onProgress((100L * sent / size).toInt())
            }
            // The answer may be lost in the restart itself.
            val answer = try {
                request(BoardRequest.UPDATE_END, intArrayOf(), UPDATE_LONG_MS, attempts = 1)
            } catch (e: IOException) {
                null
            }
            if (answer != null) allowed(answer)
        } finally {
            updating = false
        }
    }

    private fun allowed(answer: IntArray?) {
        val why = when (answer?.first()) {
            BoardResult.OK -> return
            null -> tr("A placa não respondeu a tempo")
            BoardResult.NOT_ALLOWED -> tr("Falta o toque no botão BOOT da placa. Toque nele e tente de novo em até 2 minutos.")
            BoardResult.ENGINE_ON -> tr("Desligue o motor antes de atualizar a placa.")
            BoardResult.LOW_VOLTAGE -> tr("A bateria do carro está fraca demais para atualizar agora.")
            BoardResult.BUSY -> tr("A placa está ocupada. Tente de novo em um minuto.")
            BoardResult.INTERNAL -> tr("O programa chegou estragado, e a placa o recusou.")
            else -> tr("A placa recusou a atualização (código {0}).", answer.first())
        }
        throw IOException(why)
    }

    private fun le4(v: Int) = IntArray(4) { v shr 8 * it and 0xFF }

    // endregion

    /** The answer, starting with its result, or null when the board stayed quiet. */
    private suspend fun request(kind: BoardRequest, data: IntArray, timeoutMs: Long = ANSWER_TIMEOUT_MS, attempts: Int = 2): IntArray? = lock.withLock {
        repeat(attempts) {
            var busy = 0
            while (true) {
                failure?.let { throw it }
                val wait = Pending(kind.type or 0x80, nextSeq(), CompletableDeferred())
                pending = wait
                val answer = try {
                    transport.write(BoardCodec.encode(kind.type, wait.seq, data))
                    withTimeoutOrNull(timeoutMs) { wait.answer.await() }
                } finally {
                    pending = null
                }
                if (answer == null) break
                if (answer.first() != BoardResult.BUSY || ++busy >= MAX_BUSY) return answer
                delay(BUSY_DELAY_MS)
            }
        }
        null
    }

    private fun nextSeq(): Int {
        seq = (seq + 1) and 0xFFFF
        return seq
    }

    private suspend fun listen() {
        val decoder = BoardDecoder()
        try {
            for (chunk in transport.incoming) decoder.feed(chunk).forEach(::onFrame)
            fail(IOException(tr("A ligação com a placa caiu")))
        } catch (e: IOException) {
            fail(e)
        }
    }

    private fun onFrame(frame: BoardFrame) {
        when (frame.type) {
            BoardNotice.HEARTBEAT -> Heartbeat.parse(frame.data)?.let {
                heartbeat = it
                reportMode(it)
                heartbeatAt = clock()
            }
            BoardNotice.CCD_FRAME -> onCcdFrame(frame.data)
            BoardNotice.FAULT -> if (frame.data.size >= 6) onFault(line = frame.data[4], code = frame.data[5])
            else -> pending?.let { if (it.type == frame.type && it.seq == frame.seq && frame.data.isNotEmpty()) it.answer.complete(frame.data) }
        }
    }

    private fun reportMode(beat: Heartbeat) {
        val board = hello ?: return
        onMode(
            when {
                !board.tellsWriteSwitch -> BoardMode.UNKNOWN
                beat.writeSwitch -> BoardMode.WRITING_ENABLED
                else -> BoardMode.READ_ONLY
            },
        )
    }

    private fun onFault(line: Int, code: Int) {
        when {
            line == FAULT_LINE_OBD -> obdOpen = false
            line == FAULT_LINE_LINK && code == FAULT_TAKEN_OVER -> fail(BoardTakenException())
            // It only sleeps after the car has been still for a long time.
            line == FAULT_LINE_POWER && code == FAULT_GOING_TO_SLEEP -> fail(CarSilentException(tr("Carro parado: a placa foi dormir para poupar a bateria")))
        }
    }

    private fun onCcdFrame(data: IntArray) {
        // time (4), options (1), whole message. Any option set means a bad sum or the board's own message.
        if (data.size < 7) return
        rawSink?.onMessage(data.number(0, 4), data[4], data.copyOfRange(5, data.size))
        if (data[4] != 0) return
        // Both hours come from the board's clock, which wraps round after 49 days.
        val behind = heartbeat?.let { (it.boardMs - data.number(0, 4)).toInt() } ?: 0
        if (behind > STALE_MESSAGE_MS) return
        val message = data.copyOfRange(5, data.size)
        val now = clock()
        // The modules repeat themselves many times a second; a few are enough for the screen and the recording.
        if (lastPassed[message[0]]?.let { now - it < BUS_PERIOD_MS } == true) return
        val readings = CcdDecoder.decode(message).filter { spikes.accept(it.signalId, it.value) }
        if (readings.isEmpty()) return
        lastPassed[message[0]] = now
        events.trySend(BusEvent.Readings(readings))
    }

    /** Silence must never look like good news: what the board stopped confirming is taken off the screen. */
    private suspend fun watch() {
        var blind = false
        var wasAlive = false
        while (failure == null) {
            delay(WATCH_PERIOD_MS)
            if (updating) {
                // The board leaves the car aside meanwhile, and writing its memory may hold the notices back.
                heartbeatAt = clock()
                continue
            }
            val quietFor = clock() - heartbeatAt
            if (quietFor >= HEARTBEAT_LOST_MS) {
                fail(IOException(tr("A placa parou de responder")))
                return
            }
            val nowBlind = quietFor >= HEARTBEAT_FRESH_MS
            if (nowBlind && !blind) events.trySend(BusEvent.Lost(BUS_SIGNALS + PidCatalog.ID_COOLANT))
            blind = nowBlind
            val alive = busAlive
            if (wasAlive && !alive && !nowBlind) events.trySend(BusEvent.Lost(BUS_SIGNALS))
            wasAlive = alive
            // A board that restarted listens to nothing until told again.
            if (!nowBlind && heartbeat?.ccdOn == false && hello?.can(BoardHello.CCD) == true && clock() - configuredAt > RECONFIGURE_MS) {
                obdOpen = false
                listenToCcd()
            }
        }
    }

    private fun fail(cause: IOException) {
        if (failure == null) failure = cause
        pending?.answer?.completeExceptionally(cause)
        events.close()
        transport.close()
    }

    override fun close() {
        fail(IOException(tr("Placa desconectada")))
        scope?.cancel()
    }

    companion object {
        /** Live data, freeze frame, stored, pending and permanent codes, vehicle data. Never 04 (erase) or 08 (actuate). */
        val READ_MODES = setOf(0x01, 0x02, 0x03, 0x07, 0x09, 0x0A)

        private val BUS_SIGNALS = CcdDecoder.signals.map { it.id }.toSet()

        private val CODE_MODES = setOf(0x03, 0x07, 0x0A)

        private const val NO_DATA = "NO DATA"
        private const val UNABLE = "UNABLE TO CONNECT"
        private const val OBD_ADDRESS = 0x33
        private const val OBD_HEADER = 3
        private const val SCI_ENGINE_MODULE = 1
        /** Sends on pin 6 and listens on pin 7. Expected on the 1998 Cherokee, not confirmed. */
        private const val SCI_WIRING_A = 0
        private const val SCI_7812_BAUD = 1
        private const val SCI_WAIT_ECHO = 1
        private const val SCI_TOTAL_MS = 500
        private const val SCI_GAP_MS = 50
        /** Result (1) and time (4). */
        private const val SCI_ANSWER_HEAD = 5
        private const val FIGURE_SIZE = 3
        private const val LIST_SIZE = 64
        private const val MAX_QUIET = 3
        private const val FAULT_LINE_LINK = 0
        private const val FAULT_LINE_OBD = 3
        private const val FAULT_LINE_POWER = 4
        private const val FAULT_TAKEN_OVER = 5
        private const val FAULT_GOING_TO_SLEEP = 6

        private const val ANSWER_TIMEOUT_MS = 2_000L
        /** The slow wake-up of ISO 9141-2 alone takes over two seconds. */
        private const val OPEN_TIMEOUT_MS = 6_000L
        private const val MAX_CAR_WAIT_MS = 1_000L
        private const val MAX_BUSY = 5
        /** Two full Bluetooth packets with the frame around it. */
        private const val UPDATE_BLOCK_SIZE = 472
        private const val UPDATE_BLOCK_MS = 5_000L
        /** Clearing the memory before and checking the program after. */
        private const val UPDATE_LONG_MS = 20_000L
        private const val MAX_UPDATE_JUMPS = 20
        private const val BUSY_DELAY_MS = 100L

        const val HEARTBEAT_FRESH_MS = 3_000L
        const val HEARTBEAT_LOST_MS = 8_000L
        private const val WATCH_PERIOD_MS = 500L
        private const val STALE_MESSAGE_MS = 3_000
        private const val BUS_PERIOD_MS = 250L
        private const val RECONFIGURE_MS = 3_000L
    }
}

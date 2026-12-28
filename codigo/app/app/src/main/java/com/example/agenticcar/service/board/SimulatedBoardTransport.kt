package com.example.agenticcar.service.board

import com.example.agenticcar.text.tr
import com.example.agenticcar.protocol.board.BoardCodec
import com.example.agenticcar.protocol.board.BoardDecoder
import com.example.agenticcar.protocol.board.BoardFrame
import com.example.agenticcar.protocol.board.BoardNotice
import com.example.agenticcar.protocol.board.BoardResult
import com.example.agenticcar.service.SimScenario
import com.example.agenticcar.service.SimulatedCherokeeLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Our reader board and the simulated Cherokee in one, speaking the real bytes of protocol version 1 cut in
 * random pieces. No board exists yet: passing here shows that the app follows the document, nothing more.
 */
class SimulatedBoardTransport(
    private val scenario: SimScenario = SimScenario.BOARD,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default,
    /** Trips that the board recorded by itself before the phone came; null for a board that cannot. */
    private val trips: SimulatedTrips? = null,
    /** What the board runs, for one that accepts a new program; it outlives the connection. */
    private val program: SimulatedProgram? = null,
) : BoardTransport {

    // What can go wrong, switched by tests.
    /** The board hangs: no notices and no answers. */
    @Volatile var hung = false
    /** The modules of the car stop talking on the CCD network. */
    @Volatile var networkQuiet = false
    /** The car stops answering the standard diagnosis. */
    @Volatile var diagnosisQuiet = scenario == SimScenario.BOARD_NO_OBD

    /** The engine module ignores Chrysler's own line. */
    @Volatile var moduleQuiet = false

    /** The physical GRAVAR switch. */
    @Volatile var writeSwitch = false
    var firmware = "0.1.2"

    /** Every request that reached the board, as type and data. */
    val received = ArrayList<Pair<Int, List<Int>>>()

    private val car = SimulatedCherokeeLink(scenario, clock, random)
    private val pieces = Channel<ByteArray>(Channel.UNLIMITED)
    override val incoming get() = pieces

    private val decoder = BoardDecoder()
    private var scope: CoroutineScope? = null
    private var startedAt = 0L
    private var noticeSeq = 0
    private var listening = false
    private var filter = emptySet<Int>()
    private var obdOpen = false
    private var lastObdAt = 0L
    private var valid = 0L

    @Volatile override var isConnected = false
        private set

    override suspend fun connect(address: String): String {
        val name = car.connect(address)
        car.execute("ATS0")
        startedAt = clock()
        isConnected = true
        val own = CoroutineScope(currentCoroutineContext().minusKey(Job) + SupervisorJob())
        scope = own
        own.launch { while (true) { heartbeat(); delay(1_000) } }
        own.launch { while (true) { network(); delay(200) } }
        return name
    }

    override suspend fun write(bytes: ByteArray) {
        if (!isConnected) throw IOException(tr("Placa simulada desligada"))
        for (frame in decoder.feed(bytes)) scope?.launch { answer(frame) }
    }

    override fun close() {
        isConnected = false
        pieces.close()
        car.close()
        scope?.cancel()
    }

    private suspend fun answer(frame: BoardFrame) {
        received += frame.type to frame.data.toList()
        val answer: List<Int> = when (frame.type) {
            0x01 -> listOf(BoardResult.OK, 1, 1, if (trips == null) 0x2B else 0xAB, if (program == null) 0 else 1, 0, 0) + text(program?.version ?: firmware) + text("XJ-0001")
            0x10 -> { listening = frame.data.firstOrNull() == 1; listOf(BoardResult.OK) }
            0x11 -> { filter = frame.data.toSet(); listOf(BoardResult.OK) }
            0x20 -> module(frame.data)
            0x32 -> { obdOpen = false; listOf(BoardResult.OK) }
            0x30 -> {
                delay(2_600)
                if (diagnosisQuiet) listOf(BoardResult.CAR_SILENT) else {
                    obdOpen = true
                    lastObdAt = clock()
                    listOf(BoardResult.OK, 8, 8)
                }
            }
            0x31 -> diagnosis(frame.data)
            0x50, 0x51 -> {
                delay(40)
                trips?.answer(frame.type, frame.data) ?: listOf(4)
            }
            in 0x60..0x6F -> listOf(9)
            in 0x70..0x73 -> {
                delay(if (frame.type == 0x71) 20 else 2_000)
                program?.answer(frame.type, frame.data) ?: listOf(4)
            }
            else -> listOf(4)
        }
        send(frame.type or 0x80, frame.seq, answer)
        if (frame.type == 0x72 && answer.first() == BoardResult.OK) {
            delay(1_000)
            close()
        }
    }

    /** Same order of refusals as the board's program. */
    private suspend fun module(data: IntArray): List<Int> {
        val query = data.drop(10)
        val reading = query.size == 1 && query[0] in setOf(0x10, 0x11, 0x2E) || query.size == 2 && query[0] == 0x14
        if (!reading) return listOf(9)
        if (obdOpen) return listOf(BoardResult.BUSY)
        val answer = if (moduleQuiet) null else car.moduleAnswer(query)
        delay(if (answer == null) data[4] + 256L * data[5] else 40)
        return if (answer == null) listOf(BoardResult.CAR_SILENT) + time() else listOf(BoardResult.OK) + time() + answer
    }

    private suspend fun diagnosis(data: IntArray): List<Int> {
        if (!obdOpen) return listOf(BoardResult.OBD_NOT_OPEN)
        lastObdAt = clock()
        if (diagnosisQuiet) {
            delay(data[0] + 256L * data[1])
            return listOf(BoardResult.CAR_SILENT)
        }
        val text = car.execute(data.drop(2).joinToString("") { "%02X".format(it) })
        val hex = text.substringAfter("OK\r").trim()
        if (hex.startsWith("NO DATA")) return listOf(BoardResult.CAR_SILENT)
        val message = listOf(0x48, 0x6B, 0x10) + hex.chunked(2).map { it.toInt(16) }
        return listOf(BoardResult.OK, message.size + 1) + message + (message.sum() and 0xFF)
    }

    private fun heartbeat() {
        if (obdOpen && clock() - lastObdAt > 5_000) {
            obdOpen = false
            send(BoardNotice.FAULT, noticeSeq++, time() + listOf(3, 1))
        }
        val millivolts = (car.batteryV() * 1000).roundToInt()
        val options = (if (listening) 1 else 0) or (if (obdOpen) 2 else 0) or (if (writeSwitch) 4 else 0)
        val state = if (!listening) 0 else if (networkQuiet) 1 else 2
        send(BoardNotice.HEARTBEAT, noticeSeq++, time() + le(millivolts.toLong(), 2) + options + state + le(20, 4) + le(valid, 4) + le(0, 4) + le(0, 4))
    }

    /** Notices of the board's program 0.1.1: another side took over (0, 5) and going to sleep (4, 6). */
    fun fault(line: Int, code: Int) = send(BoardNotice.FAULT, noticeSeq++, time() + listOf(line, code))

    private fun network() {
        if (networkQuiet) return
        for (message in car.busMessages()) {
            valid++
            if (listening && (filter.isEmpty() || message[0] in filter)) {
                send(BoardNotice.CCD_FRAME, noticeSeq++, time() + 0 + message.toList())
            }
        }
    }

    private fun time() = le(clock() - startedAt, 4)
    private fun le(v: Long, size: Int) = (0 until size).map { (v shr (8 * it) and 0xFF).toInt() }
    private fun text(s: String) = s.map { it.code } + 0

    private fun send(type: Int, seq: Int, data: List<Int>) {
        if (hung) return
        val bytes = BoardCodec.encode(type, seq and 0xFFFF, data.toIntArray())
        var i = 0
        while (i < bytes.size) {
            val end = (i + random.nextInt(1, 21)).coerceAtMost(bytes.size)
            pieces.trySend(bytes.copyOfRange(i, end))
            i = end
        }
    }
}

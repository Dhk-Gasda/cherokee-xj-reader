package com.example.agenticcar.service

import com.example.agenticcar.text.tr
import com.example.agenticcar.data.recording.DtcKind
import com.example.agenticcar.data.recording.ObdSessionInfo
import com.example.agenticcar.data.recording.ObdSink
import android.util.Log
import com.example.agenticcar.data.recording.Reading
import com.example.agenticcar.data.recording.SpikeFilter
import com.example.agenticcar.protocol.ccd.CcdDecoder
import com.example.agenticcar.protocol.ccd.SourceMerger
import com.example.agenticcar.protocol.obd.Elm327Parser
import com.example.agenticcar.protocol.obd.FreezeFrame
import com.example.agenticcar.protocol.obd.ObdCommand
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.protocol.sci.ModuleReading
import com.example.agenticcar.protocol.obd.PollTier
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

/** The reader works but the car does not answer: usually the ignition is off. */
class CarSilentException(message: String) : IOException(message)

/** A computer took our board over by USB. Asking for it back would cut the computer off. */
class BoardTakenException : IOException(tr("O computador assumiu a placa, e o app parou de vigiar o carro. Para voltar, desconecte e conecte de novo."))

/**
 * One connected session with an ELM327: initialise, discover everything the ECU
 * supports, then poll it forever on a tiered schedule.
 *
 * Scheduling: every supported PID has a period from its [PollTier], and the request that has been due
 * the longest goes first. On ISO 9141-2 (the 1998 Cherokee) the bus carries only a handful of
 * requests per second, far fewer than the fast tier asks for. Serving the fast tier first, as a CAN
 * car can afford to, would then leave coolant and voltage unread, and their alarms blind. On CAN, up to [MAX_BATCH] due PIDs share one
 * request, which is the biggest throughput win on a slow Bluetooth adapter.
 * PIDs that never answer are dropped after [MAX_MISSES] attempts.
 *
 * With our own board the link is also a [BusSource]. What it overhears on the car's network joins the same
 * stream, and keeps the session going when the standard diagnosis does not answer.
 */
class ObdSession(
    private val link: Elm327Link,
    private val recorder: ObdSink,
    private val adapterName: String,
    private val simulated: Boolean = false,
    private val monotonicMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    private val wallMillis: () -> Long = System::currentTimeMillis,
) {
    private val bus = link as? BusSource
    private val merger = SourceMerger()
    private val module = link as? ModuleSource

    /** Read, but still waiting for the temperature and the voltage that show whether it can be believed. */
    private var unsettled: ModuleReading? = null
    private var unsettledSince = 0L
    private var nextModuleAt = Long.MAX_VALUE
    private var moduleFailures = 0

    private enum class Kind { MODE01, VOLTAGE, DTCS }

    /** Largest believable change between two consecutive polls; bigger jumps need confirming. */
    private val spikes = SpikeFilter(SpikeFilter.OBD_RULES)

    /** Stored codes the freeze frame was last read for, so it is read once per change and not every minute. */
    private var frozenFor: List<String>? = null

    /**
     * The car had stopped answering while the reader still did. When the session then ends, whatever the
     * final error says, the ignition was most likely switched off.
     */
    var carWentQuiet = false
        private set

    private class Task(val kind: Kind, val pid: Int, val periodMillis: Long, val decodable: Boolean) {
        var nextDue = 0L
        var misses = 0
        var answered = false
    }

    /** Runs until the link fails (throws) or the coroutine is cancelled. */
    suspend fun run(onReady: () -> Unit): Nothing {
        link.initialize()
        val version = query(ObdCommand.IDENTIFY, ObdCommand.AT_TIMEOUT_MS)?.let(::firstLine)
        if (version == null) throw IOException(tr("O leitor não respondeu"))
        // Before the standard diagnosis wakes the car up, as both use the same wire.
        readModule()
        val discovered = discoverSupportedPids().ifEmpty {
            // Some adapters give up on the slow ISO 9141-2 wake-up during the automatic search.
            query(ObdCommand.PROTOCOL_ISO_9141, ObdCommand.AT_TIMEOUT_MS)
            discoverSupportedPids()
        }
        if (discovered.isEmpty() && bus?.busAlive != true) throw CarSilentException(tr(CAR_SILENT))
        val protocol = query(ObdCommand.DESCRIBE_PROTOCOL_NUMBER, ObdCommand.AT_TIMEOUT_MS)?.let(::firstLine)
        val supported = targetEngineEcu(protocol) ?: discovered
        val batchSize = if (isCan(protocol)) detectBatchSize(supported) else 1
        val vin = if (discovered.isEmpty()) null else query(ObdCommand.VIN, ObdCommand.DISCOVERY_TIMEOUT_MS)?.let(Elm327Parser::vin)
        val busSignals = if (bus?.busAlive == true) CcdDecoder.signals.map { it.id } else emptyList()

        recorder.onSessionStarted(
            ObdSessionInfo(
                adapterName = adapterName,
                adapterVersion = version,
                protocol = protocol,
                vin = vin,
                signalIds = supported.flatMap { pid -> PidCatalog.signalsOf(pid).map { it.id } } + PidCatalog.ADAPTER_VOLTAGE_ID + busSignals,
                batchSize = batchSize,
                simulated = simulated,
            ),
        )
        onReady()
        coroutineScope {
            if (bus != null) launch { followBus(bus) }
            var pids = supported
            while (true) {
                if (pids.isNotEmpty()) poll(buildTasks(pids), batchSize)
                pids = awaitDiagnosis()
            }
        }
    }

    private suspend fun followBus(bus: BusSource) {
        for (event in bus.busEvents) {
            when (event) {
                is BusEvent.Readings -> {
                    val fresh = merger.fromBus(monotonicMillis(), event.readings)
                    if (fresh.isNotEmpty()) deliver(wallMillis(), fresh)
                }
                is BusEvent.Lost -> {
                    val now = monotonicMillis()
                    recorder.onSignalsLost(event.signalIds + CcdDecoder.sharedSignals.filterNot { merger.answered(now, it) })
                }
            }
        }
    }

    /** Lives on the network alone, asking now and then whether the standard diagnosis is back. */
    private suspend fun awaitDiagnosis(): Set<Int> {
        var nextTry = monotonicMillis() + DIAGNOSIS_RETRY_MS
        var lastAlive = monotonicMillis()
        while (true) {
            if (bus?.busAlive == true) lastAlive = monotonicMillis()
            // A short pause must not end the trip; its readings are already off the screen.
            if (bus == null || !link.isConnected || monotonicMillis() - lastAlive > BUS_GRACE_MS) {
                carWentQuiet = link.isConnected
                throw if (link.isConnected) CarSilentException(tr(CAR_SILENT)) else IOException(tr("A ligação com a placa caiu"))
            }
            pollVoltage()
            readModuleAgain()
            delay(PollTier.MEDIUM.periodMillis)
            if (monotonicMillis() < nextTry) continue
            discoverSupportedPids().let { if (it.isNotEmpty()) return it }
            nextTry = monotonicMillis() + DIAGNOSIS_RETRY_MS
        }
    }

    private suspend fun discoverSupportedPids(): Set<Int> {
        val supported = sortedSetOf<Int>()
        var base = 0x00
        while (base <= 0xE0) {
            val pids = supportedPidsAt(base)
            if (pids.isEmpty()) break
            supported += pids
            // The last bit of each bitmap says whether the next range exists.
            if (base + 0x20 !in pids) break
            base += 0x20
        }
        return supported.filterNot(PidCatalog::isBitmapPid).toSortedSet()
    }

    /**
     * One `01 <base>` bitmap, retried when the reply timed out or came back garbled. A lost reply
     * used to end discovery early, so the same car showed 28, 33, 38 or 54 signals per connection.
     * A definite answer that the range is unsupported ends it immediately.
     */
    private suspend fun supportedPidsAt(base: Int): Set<Int> {
        repeat(DISCOVERY_ATTEMPTS) {
            val response = query(ObdCommand.mode01(listOf(base)), ObdCommand.DISCOVERY_TIMEOUT_MS) ?: return@repeat
            val pids = Elm327Parser.supportedPids(response, base)
            if (pids.isNotEmpty()) return pids
            val text = Elm327Parser.clean(response)
            if (DEFINITE_NO_ANSWER.any { text.contains(it) }) return emptySet()
        }
        return emptySet()
    }

    /**
     * On CAN, addresses requests to the engine ECU only and returns the PIDs it supports, or null
     * (restoring functional addressing) when the protocol is not CAN or the engine ECU does not answer.
     * With every ECU replying and headers off, the ELM327 can interleave two ECUs' multi-frame
     * replies into one corrupt value; one addressee removes that, and the transmission ECU's
     * duplicate answers.
     */
    private suspend fun targetEngineEcu(protocol: String?): Set<Int>? {
        // ATDPN prints the protocol number, prefixed by "A" when it was found automatically.
        val (setup, revert) = when (protocol?.lastOrNull()) {
            '6', '8' -> listOf(ObdCommand.HEADER_ENGINE_11BIT) to listOf(ObdCommand.HEADER_FUNCTIONAL_11BIT)
            '7', '9' -> listOf(ObdCommand.PRIORITY_29BIT, ObdCommand.HEADER_ENGINE_29BIT) to listOf(ObdCommand.HEADER_FUNCTIONAL_29BIT)
            else -> return null
        }
        setup.forEach { query(it, ObdCommand.AT_TIMEOUT_MS) }
        val pids = discoverSupportedPids()
        if (pids.isNotEmpty()) {
            Log.i(TAG, "Addressing the engine ECU only: ${pids.size} PIDs")
            return pids
        }
        Log.w(TAG, "Engine ECU did not answer physical requests; using functional addressing")
        revert.forEach { query(it, ObdCommand.AT_TIMEOUT_MS) }
        return null
    }

    /** `ATDPN` prints the protocol number; 6 and above are the CAN variants. */
    private fun isCan(protocol: String?) = (protocol?.lastOrNull()?.digitToIntOrNull(16) ?: 0) >= 6

    /** Multi-PID requests are a CAN feature; probe with real PIDs instead of trusting the protocol number. */
    private suspend fun detectBatchSize(supported: Set<Int>): Int {
        val known = supported.filter { it in PidCatalog.pids }
        val candidates = known.filter { PidCatalog.pids.getValue(it).tier == PollTier.FAST }.take(MAX_BATCH)
            .ifEmpty { known.take(MAX_BATCH) }
        if (candidates.size < 2) return 1
        // Best of a few probes: one lost reply used to drop a whole session to one PID per request.
        var answered = 0
        for (attempt in 1..DISCOVERY_ATTEMPTS) {
            val response = query(ObdCommand.mode01(candidates), ObdCommand.DISCOVERY_TIMEOUT_MS) ?: continue
            answered = maxOf(answered, Elm327Parser.mode01(response, candidates).keys.count { it in candidates })
            if (answered == candidates.size) break
        }
        return when {
            answered == candidates.size -> MAX_BATCH
            answered >= 2 -> answered
            else -> 1
        }
    }

    private fun buildTasks(supported: Set<Int>): MutableList<Task> {
        val tasks = supported.mapTo(ArrayList()) { pid ->
            val def = PidCatalog.pids[pid]
            val tier = def?.tier ?: PollTier.SLOW
            Task(Kind.MODE01, pid, tier.periodMillis, decodable = def != null)
        }
        tasks += Task(Kind.VOLTAGE, -1, PollTier.MEDIUM.periodMillis, decodable = false)
        // One kind at a time, so that the gauges are never without a turn for three requests in a row.
        for (kind in DtcKind.entries) tasks += Task(Kind.DTCS, kind.ordinal, DTC_PERIOD_MS, decodable = false)
        return tasks
    }

    /** Returns only when the diagnosis went quiet but the car's network is still talking. */
    private suspend fun poll(tasks: MutableList<Task>, batchSize: Int) {
        var silentRequests = 0
        var readerAnswers = 0
        var turn = 0
        var requestMs = 0.0
        while (true) {
            readModuleAgain()
            val now = monotonicMillis()
            val due = tasks.filter { it.nextDue <= now }.sortedBy { it.nextDue }
            if (due.isEmpty()) {
                delay((tasks.minOf { it.nextDue } - now).coerceIn(5L, 250L))
                continue
            }
            val head = if (batchSize == 1 && requestMs > SLOW_REQUEST_MS) essentialFirst(due, turn++) else due.first()
            val asked = monotonicMillis()
            when (head.kind) {
                Kind.MODE01 -> {
                    val batch = if (head.decodable && batchSize > 1) {
                        due.filter { it.kind == Kind.MODE01 && it.decodable }.take(batchSize)
                    } else {
                        listOf(head)
                    }
                    val answer = pollMode01(batch, tasks)
                    val took = (monotonicMillis() - asked).toDouble()
                    requestMs = if (requestMs == 0.0) took else requestMs * 0.9 + took * 0.1
                    if (answer == Answer.CAR) {
                        silentRequests = 0
                        readerAnswers = 0
                        carWentQuiet = false
                        continue
                    }
                    if (answer == Answer.READER_ONLY && ++readerAnswers >= QUIET_AFTER) carWentQuiet = true
                    if (++silentRequests >= MAX_SILENT_REQUESTS) {
                        if (bus?.busAlive == true) return
                        if (carWentQuiet) throw CarSilentException(tr("O carro parou de responder"))
                        throw IOException(tr("O leitor parou de responder"))
                    }
                }
                Kind.VOLTAGE -> pollVoltage()
                Kind.DTCS -> pollDtcs(DtcKind.entries[head.pid])
            }
            if (head.kind != Kind.MODE01) head.nextDue = monotonicMillis() + head.periodMillis
        }
    }

    /**
     * With a slow reader a full round takes too long for the alarms and for the distance. Two turns in
     * three then go to what they need, and the rest share the third.
     */
    private fun essentialFirst(due: List<Task>, turn: Int): Task {
        val wanted = turn % 3 != 2
        return due.firstOrNull { (it.kind == Kind.VOLTAGE || it.pid in ESSENTIAL_PIDS && it.kind == Kind.MODE01) == wanted } ?: due.first()
    }

    private enum class Answer { CAR, READER_ONLY, NOTHING }

    /** Who answered: the car with at least one of the PIDs, only the reader, or nobody in time. */
    private suspend fun pollMode01(batch: List<Task>, tasks: MutableList<Task>): Answer {
        val pids = batch.map { it.pid }
        val response = query(ObdCommand.mode01(pids), ObdCommand.OBD_TIMEOUT_MS)
        val now = monotonicMillis()
        val wall = wallMillis()
        batch.forEach { it.nextDue = now + it.periodMillis }
        val parsed = response?.let { Elm327Parser.mode01(it, pids) }.orEmpty()

        val readings = ArrayList<Reading>()
        for (task in batch) {
            val bytes = parsed[task.pid]
            if (bytes == null) {
                task.misses++
                // Advertised but never answering: stop wasting bandwidth on it.
                if (!task.answered && task.misses >= MAX_MISSES) tasks.remove(task)
                continue
            }
            task.misses = 0
            task.answered = true
            val def = PidCatalog.pids[task.pid]
            if (def != null) {
                def.decode(bytes).forEachIndexed { i, value ->
                    val id = def.signals[i].id
                    if (value != null && value.isFinite() && spikes.accept(id, value)) readings += Reading(id, value)
                }
            } else {
                val raw = bytes.take(6).fold(0L) { acc, b -> (acc shl 8) or b.toLong() }
                readings += Reading(PidCatalog.RAW_ID_BASE + task.pid, raw.toDouble())
            }
        }
        if (readings.isNotEmpty()) deliver(wall, merger.fromObd(now, readings))
        return if (parsed.isNotEmpty()) Answer.CAR else if (response != null) Answer.READER_ONLY else Answer.NOTHING
    }

    private suspend fun pollVoltage() {
        val volts = query(ObdCommand.READ_VOLTAGE, ObdCommand.AT_TIMEOUT_MS)?.let(Elm327Parser::parseVoltage) ?: return
        if (!spikes.accept(PidCatalog.ADAPTER_VOLTAGE_ID, volts.toDouble())) return
        deliver(wallMillis(), merger.fromObd(monotonicMillis(), listOf(Reading(PidCatalog.ADAPTER_VOLTAGE_ID, volts.toDouble()))))
    }

    // region the engine module, on Chrysler's own line

    private suspend fun readModule() {
        val source = module ?: return
        nextModuleAt = Long.MAX_VALUE
        val reading = try {
            source.readModule()
        } catch (e: IOException) {
            if (!link.isConnected) throw e
            null
        }
        unsettled = reading
        unsettledSince = monotonicMillis()
        if (reading == null) moduleAgainLater(good = false)
    }

    /** It interrupts the standard diagnosis, so only while the car's network keeps the temperature coming. */
    private suspend fun readModuleAgain() {
        settleModule()
        if (monotonicMillis() >= nextModuleAt && bus?.busAlive == true) readModule()
    }

    private fun moduleAgainLater(good: Boolean) {
        moduleFailures = if (good) 0 else moduleFailures + 1
        nextModuleAt = when {
            good -> monotonicMillis() + MODULE_PERIOD_MS
            moduleFailures < MODULE_ATTEMPTS -> monotonicMillis() + MODULE_RETRY_MS
            else -> Long.MAX_VALUE
        }
    }

    private fun deliver(wallMs: Long, readings: List<Reading>) {
        recorder.onReadings(wallMs, readings)
        val waiting = unsettled ?: return
        fun first(id: Int, have: Double?) = have ?: readings.firstOrNull { it.signalId == id }?.value
        unsettled = waiting.copy(
            coolantC = first(PidCatalog.ID_COOLANT, waiting.coolantC),
            volts = first(PidCatalog.ADAPTER_VOLTAGE_ID, waiting.volts),
        )
        settleModule()
    }

    private fun settleModule() {
        val waiting = unsettled ?: return
        val complete = waiting.coolantC != null && waiting.volts != null
        if (!complete && monotonicMillis() - unsettledSince < MODULE_SETTLE_MS) return
        unsettled = null
        recorder.onModule(waiting)
        moduleAgainLater(good = waiting.verified)
    }

    // endregion

    private suspend fun pollDtcs(kind: DtcKind) {
        val codes = readDtcs(kind) ?: return
        recorder.onDtcs(wallMillis(), kind, codes)
        if (kind == DtcKind.STORED && codes != frozenFor) {
            frozenFor = codes
            recorder.onFreezeFrame(if (codes.isEmpty()) null else readFreezeFrame())
        }
    }

    /**
     * Null when it could not be read. Some cars answer nothing at all when they have no codes, and that is
     * also what a lost answer or a switched-off ignition looks like. So silence is asked about again, and
     * then settled by the count of stored codes that the car gives in PID 01.
     */
    private suspend fun readDtcs(kind: DtcKind): List<String>? {
        var response = ""
        repeat(2) {
            response = query(kind.command, ObdCommand.OBD_TIMEOUT_MS) ?: return null
            // The adapter rejected the mode, e.g. 0A on old ECUs.
            if (response.contains('?')) return null
            if (Elm327Parser.answered(response, kind.responseMode)) return Elm327Parser.dtcs(response, kind.responseMode)
        }
        val status = query(ObdCommand.mode01(listOf(STATUS_PID)), ObdCommand.OBD_TIMEOUT_MS)
            ?.let { Elm327Parser.mode01(it, listOf(STATUS_PID))[STATUS_PID] } ?: return null
        val none = if (kind == DtcKind.STORED) status[0] and 0x7F == 0 else Elm327Parser.answersDtcs(response, kind.responseMode)
        return if (none) emptyList() else null
    }

    /** Null when the car has no frame or does not answer Mode 02, which is optional in practice on old cars. */
    private suspend fun readFreezeFrame(): FreezeFrame? {
        suspend fun read(pid: Int) =
            query(ObdCommand.freezeFrame(pid), ObdCommand.OBD_TIMEOUT_MS)?.let { Elm327Parser.freezeFrame(it, pid) }

        val (a, b) = read(Elm327Parser.FREEZE_CODE_PID) ?: return null
        if (a == 0 && b == 0) return null
        val values = HashMap<Int, Double>()
        for (pid in FreezeFrame.PIDS) {
            val def = PidCatalog.pids.getValue(pid)
            read(pid)?.let { bytes -> def.decode(bytes).first()?.let { values[pid] = it } }
        }
        return FreezeFrame(Elm327Parser.decodeDtc(a, b), values)
    }

    /** A timeout yields null; a dead link propagates so the service reconnects. */
    private suspend fun query(command: String, timeoutMillis: Long): String? =
        try {
            link.execute(command, timeoutMillis)
        } catch (e: IOException) {
            if (!link.isConnected) throw e
            null
        }

    private fun firstLine(response: String): String? = Elm327Parser.clean(response).lineSequence().firstOrNull()

    private companion object {
        const val TAG = "ObdSession"
        const val MAX_BATCH = 6
        const val MAX_MISSES = 5
        const val MAX_SILENT_REQUESTS = 12

        /** Requests in a row that only the reader answered before the car counts as switched off. */
        const val QUIET_AFTER = 3
        const val STATUS_PID = 0x01
        const val SLOW_REQUEST_MS = 250.0
        /** Coolant, manifold pressure (for the fuel estimate), revs and speed. */
        val ESSENTIAL_PIDS = setOf(0x05, 0x0B, 0x0C, 0x0D)
        const val DTC_PERIOD_MS = 60_000L
        const val MODULE_PERIOD_MS = 600_000L
        const val MODULE_RETRY_MS = 60_000L
        const val MODULE_ATTEMPTS = 3
        const val MODULE_SETTLE_MS = 30_000L
        const val DISCOVERY_ATTEMPTS = 3
        const val DIAGNOSIS_RETRY_MS = 60_000L
        const val BUS_GRACE_MS = 10_000L
        const val CAR_SILENT = "O carro não respondeu. A chave está ligada?"

        /** ELM327 replies meaning no ECU supports the request, as opposed to a lost or garbled reply. */
        val DEFINITE_NO_ANSWER = listOf("NO DATA", "UNABLE TO CONNECT", "?")
    }
}

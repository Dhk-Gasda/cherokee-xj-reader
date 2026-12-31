package com.example.agenticcar.service

import com.example.agenticcar.text.tr
import kotlinx.coroutines.delay
import java.io.IOException
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** What goes wrong, if anything, on the simulated drive. */
enum class SimScenario(val address: String, private val text: String) {
    NORMAL("SIMULADA:NORMAL", "Cherokee simulada"),
    OVERHEAT("SIMULADA:AQUECE", "Cherokee simulada, esquentando"),
    ALTERNATOR("SIMULADA:ALTERNADOR", "Cherokee simulada, alternador falhando"),
    FAULTS("SIMULADA:FALHAS", "Cherokee simulada, com falhas"),
    TURBO("SIMULADA:TURBO", "Cherokee simulada, com turbo"),
    BOARD("SIMULADA:PLACA", "Placa própria simulada"),
    BOARD_OVERHEAT("SIMULADA:PLACA-AQUECE", "Placa própria simulada, esquentando"),
    BOARD_NO_OBD("SIMULADA:PLACA-SO-REDE", "Placa própria simulada, só com a rede do carro"),
    BOARD_BEFORE("SIMULADA:PLACA-ANTES", "Placa própria simulada, fraca com o pé embaixo"),
    BOARD_AFTER("SIMULADA:PLACA-DEPOIS", "Placa própria simulada, depois do conserto"),
    ;

    val label: String get() = tr(text)

    /** Read through our own board instead of an ELM327. */
    val board: Boolean get() = name.startsWith("BOARD")

    companion object {
        fun byAddress(address: String): SimScenario? = entries.firstOrNull { it.address == address }
    }
}

/**
 * In-process ELM327 plus an imagined 1998 Cherokee 4.0, for testing without the car.
 *
 * It behaves like an ISO 9141-2 car, which is what the 1998 model is expected to be: the
 * `BUS INIT` banner, one PID per request, no CAN framing, ~150 ms per reply and no VIN. The list of
 * PIDs in [SUPPORTED_PIDS] is an assumption. Nobody has read the real car yet, so passing here
 * shows that the app works, not that the car will answer the same way.
 */
class SimulatedCherokeeLink(
    private val scenario: SimScenario = SimScenario.NORMAL,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default,
) : Elm327Link {

    @Volatile private var connectedAt: Long? = null
    private val faulty = scenario == SimScenario.FAULTS
    private val turbo = scenario == SimScenario.TURBO
    /** Short of fuel under load, as with a clogged filter; [SimScenario.BOARD_AFTER] is the same drive with it replaced. */
    private val starving = scenario == SimScenario.BOARD_BEFORE
    private val pulls = starving || scenario == SimScenario.BOARD_AFTER
    private var spaces = true
    private var busReady = false

    override val isConnected: Boolean get() = connectedAt != null

    override suspend fun connect(address: String): String {
        delay(600)
        connectedAt = clock()
        spaces = true
        busReady = false
        return scenario.label
    }

    override suspend fun execute(command: String, timeoutMillis: Long): String {
        val start = connectedAt ?: throw IOException(tr("Leitor simulado desligado"))
        val cmd = command.uppercase().filterNot { it.isWhitespace() }
        val adapterOnly = cmd.startsWith("AT")
        delay(if (adapterOnly) random.nextLong(15, 40) else random.nextLong(120, 180))
        val t = (clock() - start) / 1000.0

        return when {
            cmd == "ATZ" -> {
                spaces = true
                busReady = false
                "\r\rELM327 v1.5\r\r"
            }
            cmd == "ATI" -> "ELM327 v1.5\r\r"
            cmd == "ATS0" -> { spaces = false; "OK\r\r" }
            cmd == "ATDPN" -> "A3\r\r"
            cmd == "ATRV" -> "${(stateAt(t).volts * 10).roundToInt() / 10.0}V\r\r"
            adapterOnly -> "OK\r\r"
            // P0171 confirmed and P0505 pending on the faulty car; up to three codes per line, zero-padded.
            cmd == "03" -> reply(listOf(0x43) + (if (faulty) listOf(0x01, 0x71) else listOf(0, 0)) + listOf(0, 0, 0, 0))
            cmd == "07" -> reply(listOf(0x47) + (if (faulty) listOf(0x05, 0x05) else listOf(0, 0)) + listOf(0, 0, 0, 0))
            faulty && cmd.startsWith("02") && cmd.length == 6 -> freezeFrame(cmd.substring(2, 4).toInt(16))
            // One PID only: this bus has no multi-PID requests.
            cmd.startsWith("01") && cmd.length == 4 -> mode01(cmd.substring(2).toInt(16), stateAt(t), t)
            else -> "NO DATA\r\r"
        }
    }

    override fun close() {
        connectedAt = null
    }

    /**
     * What the modules would be telling each other on the CCD network at this moment, id and sum included.
     * The oil pressure, tank and air values are invented.
     */
    internal fun busMessages(): List<IntArray> {
        val s = stateAt((clock() - (connectedAt ?: return emptyList())) / 1000.0)
        fun u(v: Double) = v.roundToInt().coerceIn(0, 255)
        val running = s.rpm > 0
        val oil = if (running) (15 + s.rpm / 50).coerceAtMost(60.0) else 0.0
        return listOf(
            intArrayOf(0xE4, u(s.rpm / 32), u((if (running) 25 + s.load * 0.75 else 95.0) / 0.4121)),
            intArrayOf(0x24, u(s.speed / 1.609344), u(s.speed)),
            intArrayOf(0xD4, u(s.volts / 0.0625), u(14.2 / 0.0625)),
            intArrayOf(0x8C, u(s.coolant + 128), u(35.0 + 128)),
            intArrayOf(0x0C, u(s.volts / 0.125), u(oil / 0.5), u(s.coolant + 64), u(35.0 + 64)),
            intArrayOf(0x25, u(0.6 * 255)),
            intArrayOf(0xEC, 0, 0),
        ).map { it + (it.sum() and 0xFF) }
    }

    /** The engine module on Chrysler's own line, with the conversions the app expects; null for what it would not answer. */
    internal fun moduleAnswer(query: List<Int>): List<Int>? {
        val s = stateAt((clock() - (connectedAt ?: return null)) / 1000.0)
        fun sum(b: List<Int>) = b + (b.sum() and 0xFF)
        // A gearbox solenoid that the standard codes do not mention.
        val stored = if (scenario == SimScenario.BOARD_OVERHEAT) listOf(0xC7) else emptyList()
        return when (query.first()) {
            0x10, 0x2E -> sum(query + (if (query.first() == 0x10) stored else emptyList()) + 0xFE)
            0x11 -> query + listOf(0, 0)
            0x14 -> when (query[1]) {
                0x05 -> s.coolant + 128
                0x08 -> 0.6 / 0.0196
                0x0A -> s.volts / 0.0625
                0x11 -> s.rpm / 32
                0x24 -> 14.2 / 0.0625
                0x0F -> 95 / 0.412
                else -> null
            }?.let { query + it.roundToInt().coerceIn(0, 255) }
            else -> null
        }
    }

    internal fun batteryV(): Double = stateAt((clock() - (connectedAt ?: clock())) / 1000.0).volts

    private fun mode01(pid: Int, s: State, t: Double): String {
        val data = dataFor(pid, s, t) ?: return "NO DATA\r\r"
        return reply(listOf(0x41, pid) + data)
    }

    /** Kept from the moment P0171 was set: warm engine, idling. */
    private fun freezeFrame(pid: Int): String {
        val data = when (pid) {
            0x02 -> listOf(0x01, 0x71)
            0x04 -> u8(24 * 2.55)
            0x05 -> u8(96.0 + 40)
            0x06 -> u8(9 * 1.28 + 128)
            0x07 -> u8(16 * 1.28 + 128)
            0x0B -> listOf(55)
            0x0C -> listOf(0x10, 0xE0)
            0x0D -> listOf(0)
            else -> return "NO DATA\r\r"
        }
        return reply(listOf(0x42, pid, 0x00) + data)
    }

    private fun reply(bytes: List<Int>): String {
        val banner = if (busReady) "" else "SEARCHING...BUS INIT: OK\r".also { busReady = true }
        return banner + bytes.joinToString(if (spaces) " " else "") { "%02X".format(it) } + "\r\r"
    }

    private class State(val rpm: Double, val speed: Double, val load: Double, val throttle: Double, val volts: Double, val coolant: Double)

    /** Key on for 8 s, then a repeating city lap: idle, pull away, cruise at 60 km/h, brake. */
    private fun stateAt(t: Double): State {
        fun j(span: Double) = random.nextDouble(-span, span)
        if (t < ENGINE_START_S) return State(0.0, 0.0, 0.0, 12.0, 12.5, START_C)
        val volts = when (scenario) {
            SimScenario.ALTERNATOR -> (14.1 - (t - 60).coerceAtLeast(0.0) * 0.02).coerceAtLeast(11.6)
            else -> 14.1
        }
        val coolant = coolantAt(t)
        val lap = (t - ENGINE_START_S) % LAP_S
        if (pulls && lap in 30.0..<80.0) return if (lap < 52) {
            State(1_650 + j(30.0), 60 + 3 * sin(lap / 5), 34 + j(3.0), 21 + j(1.0), volts, coolant)
        } else {
            val p = (lap - 52) / 28
            State(2_000 + 2_200 * p + j(30.0), 60 + 45 * p, 92 + j(2.0), 84.0, volts, coolant)
        }
        return when {
            lap < 15 -> State((if (faulty) 1_080 else 750) + j(25.0), 0.0, 22 + j(2.0), 12.0, volts, coolant)
            lap < 30 -> {
                val p = (lap - 15) / 15
                val gear = (p * 3) % 1.0
                State(1_300 + 1_300 * gear + j(40.0), 60 * p, 65 + j(5.0), 38 + j(2.0), volts, coolant)
            }
            lap < 80 -> State(1_650 + j(30.0), 60 + 3 * sin(lap / 5), 34 + j(3.0), 21 + j(1.0), volts, coolant)
            else -> {
                val p = (lap - 80) / 10
                State(1_500 - 700 * p + j(30.0), (if (pulls) 105 else 60) * (1 - p), 12 + j(2.0), 12.0, volts, coolant)
            }
        }
    }

    private fun coolantAt(t: Double): Double {
        val warm = (START_C + (t - ENGINE_START_S) * 0.5).coerceAtMost(NORMAL_C)
        if ((scenario != SimScenario.OVERHEAT && scenario != SimScenario.BOARD_OVERHEAT) || t < HEATING_FROM_S) return warm
        // Climbs past both alarm levels, stays there for a while and comes back down.
        val peakAt = HEATING_FROM_S + (PEAK_C - NORMAL_C) / 0.2
        return if (t < peakAt + 40) {
            (NORMAL_C + (t - HEATING_FROM_S) * 0.2).coerceAtMost(PEAK_C)
        } else {
            (PEAK_C - (t - peakAt - 40) * 0.5).coerceAtLeast(NORMAL_C)
        }
    }

    /** Raw data bytes for one PID, using the inverse of each SAE J1979 formula. */
    private fun dataFor(pid: Int, s: State, t: Double): List<Int>? {
        if (pid == 0) return bitmap()
        if (pid !in SUPPORTED_PIDS) return null
        val running = s.rpm > 0
        val pushing = turbo && s.load > 55
        val floored = pulls && s.throttle > 60
        return when (pid) {
            0x01 -> listOf(if (faulty) 0x81 else 0x00, 0x07, 0x65, if (faulty) 0x05 else 0x00)
            0x03 -> listOf(if (pushing || floored) 4 else if (running) 2 else 0, 0)
            0x04 -> u8(s.load * 255 / 100)
            0x05 -> u8(s.coolant + 40)
            0x06 -> u8(random.nextDouble(-3.0, 3.0) * 1.28 + 128)
            // An air leak matters most at idle, when the engine breathes little.
            0x07 -> u8((if (faulty) (if (s.speed < 1) 16.0 else 5.0) else if (starving && s.speed > 30) 18.0 else 2.0) * 1.28 + 128)
            // The factory sensor stops just above 1 bar, however hard the turbo pushes.
            0x0B -> u8(if (pushing) 103.0 else if (running) (if (faulty && s.speed < 1) 38 else 25) + s.load * 0.75 else 95.0)
            0x0C -> (s.rpm * 4).roundToInt().let { listOf(it shr 8, it and 0xFF) }
            0x0D -> u8(s.speed)
            0x0E -> u8((if (running) 12 + s.rpm / 200 else 0.0) * 2 + 128)
            0x0F -> u8((if (turbo) 55.0 else 35.0) + 40)
            0x11 -> u8(s.throttle * 255 / 100)
            0x13 -> listOf(0x03)
            0x14 -> u8((if (floored && starving) 0.12 else if (pushing || floored) 0.86 else if (running) 0.45 + 0.35 * sin(t * 2 * PI * 0.8) else 0.1) / 0.005) + listOf(0xFF)
            0x15 -> u8((if (running) 0.65 else 0.1) / 0.005) + listOf(0xFF)
            0x1C -> listOf(1)
            else -> null
        }
    }

    private fun bitmap(): List<Int> {
        var bits = 0L
        for (pid in SUPPORTED_PIDS) bits = bits or (1L shl (32 - pid))
        return listOf(24, 16, 8, 0).map { ((bits shr it) and 0xFF).toInt() }
    }

    private fun u8(v: Double) = listOf(v.roundToInt().coerceIn(0, 255))

    companion object {
        /** Assumed: typical of a 1998 speed-density engine. No MAF, fuel rate, fuel level or oil pressure. */
        val SUPPORTED_PIDS = setOf(
            0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x11, 0x13, 0x14, 0x15, 0x1C,
        )
        private const val ENGINE_START_S = 8.0
        private const val LAP_S = 90.0
        private const val START_C = 70.0
        private const val NORMAL_C = 98.0
        private const val PEAK_C = 118.0
        private const val HEATING_FROM_S = 70.0
    }
}

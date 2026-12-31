package com.example.agenticcar.checkup

import com.example.agenticcar.text.Units
import com.example.agenticcar.text.tr
import com.example.agenticcar.alerts.AlertThresholds
import com.example.agenticcar.data.EngineControl
import com.example.agenticcar.data.EngineSetup
import com.example.agenticcar.data.EngineState
import com.example.agenticcar.data.recording.BlockCodec.Point
import com.example.agenticcar.protocol.mcp.TelemetryQueries
import com.example.agenticcar.protocol.obd.FreezeFrame
import com.example.agenticcar.protocol.obd.Monitors
import com.example.agenticcar.protocol.ccd.CcdDecoder
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.protocol.sci.ModuleCodes
import com.example.agenticcar.protocol.sci.ModuleReading
import com.example.agenticcar.protocol.sci.ModuleReading.Companion.hex
import com.example.agenticcar.protocol.sci.ModuleValues
import kotlin.math.abs
import kotlin.math.sqrt

enum class Severity { STOP, FIX_SOON, WATCH }

/** The part of the check-up a finding came from, to know later whether another trip looked at the same thing. */
enum class Area { CODES, MODULE, COOLANT, CRANK, CHARGING, MIXTURE, OXYGEN, FULL_LOAD, IDLE, TURBO, ORIGINAL, SPEEDOMETER, FULL_LOAD_AIR }

/** One possible fault: what was seen, and what to look at from the simplest and cheapest on. */
data class Finding(
    val severity: Severity,
    val title: String,
    val evidence: String,
    val checks: List<String>,
    /** The reading shows the problem itself. Otherwise it is a clue: other causes give the same sign. */
    val direct: Boolean = false,
    val area: Area? = null,
)

/** How the car was being driven; many faults only show in one of these. */
enum class Regime {
    IDLE,
    SLOW,
    CITY,
    ROAD,
    DECEL;

    val label: String
        get() = when (this) {
            IDLE -> tr("Parado")
            SLOW -> tr("Até {0}", Units.text(20.0, "km/h"))
            CITY -> tr("{0} a {1}", Units.number(20.0, "km/h"), Units.text(60.0, "km/h"))
            ROAD -> tr("Acima de {0}", Units.number(60.0, "km/h"))
            DECEL -> tr("Reduzindo")
        }
}

data class RegimeStats(
    val regime: Regime,
    val seconds: Int,
    val rpm: Double?,
    val coolantC: Double?,
    val volts: Double?,
    /** Short plus long-term trim: positive means the engine computer is adding fuel. */
    val trimPct: Double?,
    val mapKpa: Double?,
    val intakeAirC: Double? = null,
    /** Without the warm-up, so it can be compared with another trip. */
    val warmCoolantC: Double? = null,
)

data class CheckupReport(
    val findings: List<Finding>,
    val regimes: List<RegimeStats>,
    /** Checks that had enough data and found nothing. */
    val fine: List<String>,
    /** Checks this recording could not answer, with the reason. Never to be read as "fine". */
    val unanswered: List<String>,
    /** The same driving situations on the original engine, when this trip was made on a changed one. */
    val original: List<RegimeStats> = emptyList(),
    /** Figures the engine module gave on Chrysler's own line; empty unless they proved right. */
    val module: List<String> = emptyList(),
    /** Areas with enough data for an answer, good or bad. */
    val judged: Set<Area> = emptySet(),
)

/** [stored] and [pending] are null when the codes were never read, which is not the same as "no codes". */
data class Codes(
    val stored: List<String>?, val pending: List<String>?, val milOn: Boolean?, val freezeFrame: FreezeFrame? = null, val module: ModuleReading? = null,
    /** False when nobody asked the car: the board recording alone only listens. */
    val asked: Boolean = true,
)

/**
 * This very car when it was known to run well, taken from a trip the user marked: its fuel trims at idle
 * and moving, and its averages. Brazilian petrol has up to 32 % ethanol, which may keep the trims of a
 * healthy car well above zero.
 */
data class Reference(val tripId: Long, val idle: Double?, val moving: Double?, val regimes: List<RegimeStats> = emptyList())

/**
 * Looks through one recorded trip for signs of trouble. It names suspects to check; it cannot
 * confirm any of them, and a trip says nothing about speeds and loads that were not driven.
 *
 * The limits are general ones for petrol engines of this kind, except the alarm levels, which are the
 * ones set in the app. Figures from the service manual are marked as such.
 */
object Checkup {

    private const val ID_STFT = 0x06
    private const val ID_LTFT = 0x07
    private const val ID_O2_UPSTREAM = 0x14
    private const val ID_FUEL_SYSTEM = 0x03
    private const val CLOSED_LOOP = 2.0

    /** Every signal the checks look at. */
    val SIGNALS = listOf(
        PidCatalog.ID_RPM, PidCatalog.ID_SPEED, PidCatalog.ID_COOLANT, PidCatalog.ADAPTER_VOLTAGE_ID, ID_STFT, ID_LTFT,
        PidCatalog.ID_INTAKE_MAP, PidCatalog.ID_INTAKE_AIR_TEMP, ID_O2_UPSTREAM, PidCatalog.ID_GPS_SPEED, PidCatalog.ID_MONITORS,
        ID_FUEL_SYSTEM, PidCatalog.ID_THROTTLE, CcdDecoder.ID_OIL_PRESSURE,
    )

    const val WARM_C = 80.0
    private const val MIN_SECONDS = 20
    /** Above the car's own normal. */
    private const val TRIM_RISE = 10.0
    /** Between idle and moving, relative to the usual difference. */
    private const val TRIM_GAP = 8.0
    /** Without a normal to compare with, ethanol alone may explain anything below this. */
    private const val TRIM_LIMIT_UNKNOWN = 20.0
    private const val WARM_UP_LIMIT_S = 15 * 60
    /** The service manual's thermostat starts to open at about 90 °C. */
    private const val THERMOSTAT_C = 88.0
    private const val IDLE_HIGH_RPM = 1_000.0
    private const val IDLE_LOW_RPM = 550.0
    private const val IDLE_SPREAD_RPM = 90.0
    private const val IDLE_MAP_HIGH_KPA = 50.0
    private const val IDLE_MAP_LOW_KPA = 23.0
    private const val IDLE_MAP_RISE_KPA = 8.0
    private const val WARM_REFERENCE_S = 300
    /** Nearly full manifold pressure: the pedal is well down. */
    private const val LOAD_SETTLE_S = 4
    private const val LOADED_KPA = 88.0
    private const val ATMOSPHERE_KPA = 101.0
    private const val BOOST_KPA = 108.0
    /** Owners report head gasket trouble on the untouched 4.0 above about 8 psi (55 kPa). */
    private const val BOOST_LIMIT_KPA = 55.0
    /** Owners report 49 to 60 °C at 6 psi on a 32 °C day. */
    private const val INTAKE_HOT_C = 65.0
    private const val HOTTER_C = 6.0
    private val IDLE_THROTTLE = 5.0..19.5
    private const val O2_MIN_SWING_V = 0.3
    private const val SPEED_ERROR = 0.08
    private const val CHARGE_GAP_V = 1.0
    private val TPS_MINIMUM_V = 0.2..1.0

    /** The car's state at one second of the trip. */
    internal class Row(
        val tMs: Int, val rpm: Double, val speed: Double, val coolant: Double?, val volts: Double?, val stft: Double?, val ltft: Double?,
        val map: Double?, val iat: Double?, val gpsSpeed: Double?, val throttle: Double?, val closedLoop: Boolean, val regime: Regime, val runningFor: Int,
    ) {
        val warm get() = coolant != null && coolant >= WARM_C
        val trim get() = if (stft != null && ltft != null) stft + ltft else null
    }

    /** [baseline] is this same engine running well; [original] is the engine before it was changed. */
    fun run(
        series: Map<Int, List<Point>>, endMs: Int, codes: Codes, levels: AlertThresholds, baseline: Reference? = null,
        engine: EngineState = EngineState(), original: Reference? = null,
    ): CheckupReport {
        val rows = rows(series, endMs)
        val findings = ArrayList<Finding>()
        val fine = ArrayList<String>()
        val unanswered = ArrayList<String>()

        val judged = HashSet<Area>()
        fun look(area: Area, check: () -> Unit) {
            val found = findings.size
            val good = fine.size
            check()
            for (i in found until findings.size) findings[i] = findings[i].copy(area = area)
            if (findings.size > found || fine.size > good) judged += area
        }

        look(Area.CODES) { codes(codes, engine, findings, fine, unanswered) }
        codes.module?.let { look(Area.MODULE) { module(it, codes, engine, findings, fine, unanswered) } }
        monitors(series[PidCatalog.ID_MONITORS]?.lastOrNull()?.value, fine, unanswered)
        look(Area.COOLANT) { coolant(rows, levels, engine, findings, fine, unanswered) }
        look(Area.CRANK) { crankSensor(series, findings) }
        look(Area.CHARGING) { charging(rows, levels, findings, fine, unanswered) }
        if (engine.control == EngineControl.FACTORY) {
            look(Area.MIXTURE) { mixture(rows, baseline, findings, fine, unanswered) }
            look(Area.OXYGEN) { oxygenSensor(series[ID_O2_UPSTREAM].orEmpty(), rows, findings, fine, unanswered) }
            look(Area.FULL_LOAD) { fullLoad(series[ID_O2_UPSTREAM].orEmpty(), rows, engine, findings, fine) }
        } else {
            unanswered += tr("Mistura e sonda: quem comanda o combustível é a injeção programável, então o ajuste do módulo original pode não mostrar a mistura real. Veja a sonda nela.")
        }
        look(Area.IDLE) { idle(rows, baseline, engine, findings, fine, unanswered) }
        if (engine.setup == EngineSetup.TURBO) look(Area.TURBO) { turbo(rows, engine, findings, fine, unanswered) }
        val now = regimes(rows)
        val before = original?.regimes.orEmpty()
        look(Area.ORIGINAL) { hotterThanOriginal(now, before, findings) }
        look(Area.SPEEDOMETER) { speedometer(rows, findings, fine, unanswered) }
        // No verdict on purpose: the conversion has not been checked against the car's own gauge.
        val oil = series[CcdDecoder.ID_OIL_PRESSURE].orEmpty()
        unanswered += if (oil.isEmpty()) {
            tr("Pressão do óleo: o leitor comum não deve mostrar. Use o ponteiro do carro.")
        } else {
            tr("Pressão do óleo: a placa leu de %.0f a %.0f psi pela rede do carro. A conta ainda precisa ser confirmada na XJ, então compare com o ponteiro antes de confiar.")
                .format(oil.minOf { it.value }, oil.maxOf { it.value })
        }

        return CheckupReport(findings.sortedBy { it.severity }, now, fine, unanswered, before, codes.module?.let(::moduleLines).orEmpty(), judged)
    }

    internal fun rows(series: Map<Int, List<Point>>, endMs: Int): List<Row> {
        fun at(id: Int, t: Int) = series[id]?.let { TelemetryQueries.valueAt(it, t) }
        val out = ArrayList<Row>()
        var running = 0
        for (t in 0..endMs step 1_000) {
            val rpm = at(PidCatalog.ID_RPM, t) ?: continue
            val speed = at(PidCatalog.ID_SPEED, t) ?: continue
            running = if (rpm > 400) running + 1 else 0
            if (running == 0) continue
            val before = at(PidCatalog.ID_SPEED, t - 3_000) ?: speed
            val regime = when {
                speed < 1 -> Regime.IDLE
                before - speed >= 6 -> Regime.DECEL
                speed <= 20 -> Regime.SLOW
                speed <= 60 -> Regime.CITY
                else -> Regime.ROAD
            }
            out += Row(
                t, rpm, speed, at(PidCatalog.ID_COOLANT, t), at(PidCatalog.ADAPTER_VOLTAGE_ID, t), at(ID_STFT, t), at(ID_LTFT, t),
                at(PidCatalog.ID_INTAKE_MAP, t), at(PidCatalog.ID_INTAKE_AIR_TEMP, t), at(PidCatalog.ID_GPS_SPEED, t),
                at(PidCatalog.ID_THROTTLE, t), at(ID_FUEL_SYSTEM, t)?.let { it == CLOSED_LOOP } ?: true, regime, running,
            )
        }
        return out
    }

    private fun regimes(rows: List<Row>) = Regime.entries.mapNotNull { regime ->
        val r = rows.filter { it.regime == regime }
        if (r.isEmpty()) return@mapNotNull null
        RegimeStats(
            regime, r.size, r.mean { it.rpm }, r.mean { it.coolant }, r.mean { it.volts }, r.mean { it.trim }, r.mean { it.map }, r.mean { it.iat }, r.filter { it.warm }.mean { it.coolant },
        )
    }

    private fun codes(codes: Codes, engine: EngineState, findings: MutableList<Finding>, fine: MutableList<String>, unanswered: MutableList<String>) {
        val stored = codes.stored
        val doubt = if (engine.control == EngineControl.FACTORY) "" else tr(" Com a injeção programável, pode ser só um sensor ou bico que saiu do módulo original.")
        if (stored == null) {
            unanswered += if (codes.asked) tr("Códigos de falha: o carro não respondeu à leitura.")
            else tr("Códigos de falha: gravando sozinha, a placa só ouve a rede e não pergunta os códigos.")
        } else {
            for (code in stored) {
                val info = DtcTable.describe(code)
                findings += Finding(Severity.FIX_SOON, "$code: ${info.title}", tr("Código de falha confirmado pelo módulo do motor.") + frozen(code, codes.freezeFrame) + doubt, info.checks, info.direct)
            }
            if (stored.isEmpty()) fine += tr("Nenhum código de falha confirmado")
        }
        for (code in codes.pending.orEmpty() - stored.orEmpty().toSet()) {
            val info = DtcTable.describe(code)
            findings += Finding(Severity.WATCH, "$code: ${info.title}", tr("Código pendente: apareceu, mas ainda não se confirmou.{0}", doubt), info.checks, info.direct)
        }
        if (codes.milOn == true && stored.isNullOrEmpty()) {
            findings += Finding(
                Severity.FIX_SOON, tr("Luz de injeção acesa sem código lido"),
                tr("O módulo diz que a luz está acesa, mas o leitor não trouxe o código."),
                listOf(tr("Ler de novo com a chave ligada e o motor desligado"), tr("Ler com outro aparelho, na oficina")),
            )
        }
    }

    /**
     * Faults and figures from Chrysler's own line. The meaning of the numbers was never compared with this car,
     * so they are clues however sure the module is, and a fault the standard codes already told is not repeated.
     */
    private fun module(m: ModuleReading, codes: Codes, engine: EngineState, findings: MutableList<Finding>, fine: MutableList<String>, unanswered: MutableList<String>) {
        val told = (codes.stored.orEmpty() + codes.pending.orEmpty()).toSet()
        val stored = m.stored.orEmpty().distinct()
        val passing = (m.pending.orEmpty() + m.oneTrip.orEmpty()).distinct() - stored.toSet()
        for (id in stored + passing) {
            if (ModuleCodes.standardCode(id) in told) continue
            val info = ModuleCodes.describe(id)
            findings += Finding(
                Severity.WATCH, info.title,
                tr("O módulo do motor {0} a falha {1} na linha própria da Chrysler, e ela não apareceu nos códigos comuns. O significado vem de uma lista de outros Chrysler, ainda não conferida nesta XJ.", if (id in stored) tr("guardou") else tr("notou, ainda sem confirmar,"), id.hex()) +
                    if (engine.control == EngineControl.FACTORY) "" else tr(" Com a injeção programável, pode ser só um sensor ou bico que saiu do módulo original."),
                info.checks,
            )
        }
        when {
            m.stored == null -> unanswered += tr("Falhas na linha própria da Chrysler: o módulo não respondeu a essa parte.")
            m.stored.isEmpty() && passing.isEmpty() -> if (m.verified) fine += tr("Nenhuma falha guardada na linha própria da Chrysler") else
                unanswered += tr("Falhas na linha própria da Chrysler: a lista veio vazia, mas ainda não dá para confiar nessa leitura.")
        }
        if (!m.verified) {
            unanswered += tr("Dados da linha própria da Chrysler: a água e a tensão lidas por ela não puderam ser confirmadas com a leitura comum, então os valores ficam de fora.")
            return
        }
        val volts = m.value(ModuleValues.BATTERY)
        val target = m.value(ModuleValues.CHARGE_TARGET)
        if (volts != null && target != null && (m.value(ModuleValues.RPM) ?: 0.0) > 400 && target in 12.0..16.0 && target - volts >= CHARGE_GAP_V) {
            findings += Finding(
                Severity.WATCH, tr("Alternador não chega à tensão pedida"), tr("O módulo pede {0} V e a bateria está em {1} V, com o motor ligado.", f(target, 1), f(volts, 1)),
                DtcTable.describe("P1682").checks,
            )
        }
        val throttle = m.value(ModuleValues.TPS_MINIMUM)
        if (engine.control == EngineControl.FACTORY && throttle != null && throttle !in TPS_MINIMUM_V) {
            findings += Finding(
                Severity.WATCH, tr("Tensão mínima do sensor da borboleta fora do normal"), tr("O módulo aprendeu {0} V com o pé fora do acelerador. O esperado fica perto de 0,2 a 1 V.", f(throttle, 2)),
                DtcTable.describe("P0122").checks,
            )
        }
    }

    private fun moduleLines(m: ModuleReading): List<String> =
        if (!m.verified) emptyList() else ModuleValues.all.mapNotNull { v -> m.value(v.id)?.let { "${v.label}: ${Units.text(it, v.unit, v.decimals)}" } }

    /** The driving situation in which the car recorded [code], when it kept one. */
    private fun frozen(code: String, frame: FreezeFrame?): String {
        if (frame == null || frame.code != code) return ""
        fun v(id: Int, text: (Double) -> String) = frame.values[id]?.let(text)
        val stft = frame.values[ID_STFT]
        val ltft = frame.values[ID_LTFT]
        val parts = listOfNotNull(
            v(PidCatalog.ID_COOLANT) { tr("água a {0}", c(it)) },
            v(PidCatalog.ID_RPM) { "${f(it)} rpm" },
            v(PidCatalog.ID_SPEED) { if (it < 1) tr("carro parado") else Units.text(it, "km/h") },
            v(PidCatalog.ID_ENGINE_LOAD) { tr("carga de {0} %", f(it)) },
            v(PidCatalog.ID_INTAKE_MAP) { tr("coletor em {0}", kpa(it)) },
            if (stft != null && ltft != null) tr("ajuste de combustível de {0} %", signed(stft + ltft)) else null,
        )
        return if (parts.isEmpty()) "" else tr(" Quando a falha apareceu: {0}.", parts.joinToString(", "))
    }

    private fun monitors(packed: Double?, fine: MutableList<String>, unanswered: MutableList<String>) {
        val tests = packed?.let { Monitors.decode(it.toInt()) }.orEmpty()
        val open = tests.filterNot { it.complete }.map { it.name }
        when {
            tests.isEmpty() -> unanswered += tr("Autotestes do carro: ele não informou quais já terminaram.")
            open.isEmpty() -> fine += tr("Autotestes do carro terminados: {0}", tests.joinToString(", ") { it.name })
            else -> unanswered += tr("Autotestes que o carro ainda não terminou: {0}. Uma falha aí pode ainda não ter virado código.", open.joinToString(", "))
        }
    }

    private fun coolant(rows: List<Row>, levels: AlertThresholds, engine: EngineState, findings: MutableList<Finding>, fine: MutableList<String>, unanswered: MutableList<String>) {
        val read = rows.filter { it.coolant != null }
        if (read.size < MIN_SECONDS) {
            unanswered += tr("Temperatura da água: sem leitura suficiente.")
            return
        }
        val max = read.maxOf { it.coolant!! }
        if (max >= levels.coolantAttentionC) {
            val stopped = read.filter { it.warm && it.regime == Regime.IDLE }
            val moving = read.filter { it.warm && it.speed > 40 }
            val a = stopped.mean { it.coolant }
            val b = moving.mean { it.coolant }
            val comparable = stopped.size >= MIN_SECONDS && moving.size >= MIN_SECONDS && a != null && b != null
            val flow = listOf(tr("Nível do arrefecimento, só com o motor frio"), tr("Vazamentos, mangueiras e tampa do reservatório")) +
                if (engine.setup == EngineSetup.TURBO) listOf(tr("Linhas de água e de óleo do turbo, e se ele tapa o ar do radiador")) else emptyList()
            val (where, checks) = when {
                comparable && a!! - b!! >= 4 -> tr(" Esquenta mais parado (média {0}) do que andando ({1}).", c(a), c(b)) to
                    flow + listOf(tr("Ventoinha elétrica: pelo manual, liga entre {0} e {1}. Veja relé e fusíveis", Units.number(103.0, "°C"), c(106.0)), tr("Embreagem viscosa da hélice"), tr("Radiador sujo por fora"))
                comparable && b!! - a!! >= 4 -> tr(" Esquenta mais andando (média {0}) do que parado ({1}).", c(b), c(a)) to
                    flow + listOf(tr("Válvula termostática"), tr("Radiador entupido por dentro"), tr("Bomba d'água"))
                else -> "" to flow + listOf(tr("Ventoinha elétrica e embreagem da hélice"), tr("Válvula termostática"), tr("Radiador"), tr("Bomba d'água"))
            }
            findings += Finding(
                if (max >= levels.coolantCriticalC) Severity.STOP else Severity.FIX_SOON,
                tr("Motor esquentando demais"), tr("A água chegou a {0}.{1}", c(max), where), checks, direct = true,
            )
            return
        }
        val late = read.filter { it.runningFor >= WARM_UP_LIMIT_S }
        when {
            late.size >= MIN_SECONDS && late.maxOf { it.coolant!! } < THERMOSTAT_C -> findings += Finding(
                Severity.WATCH, tr("Motor não chega à temperatura normal"),
                tr("Com mais de {0} minutos ligado, a água não passou de {1}.", WARM_UP_LIMIT_S / 60, c(late.maxOf { it.coolant!! })),
                listOf(tr("Válvula termostática presa aberta (abre perto de {0})", c(90.0)), tr("Sensor de temperatura da água")),
            )
            max < WARM_C -> unanswered += tr("Temperatura da água: a viagem foi curta demais para o motor esquentar.")
            else -> fine += tr("Água até {0}", c(max))
        }
    }

    /**
     * The crankshaft sensor of the 4.0 can fail hot without setting a code. Zero rpm only counts while the
     * wheels turn and the car still answers; when everything goes at once it is the reader or the key.
     */
    private fun crankSensor(series: Map<Int, List<Point>>, findings: MutableList<Finding>) {
        val speed = series[PidCatalog.ID_SPEED].orEmpty()
        val drops = series[PidCatalog.ID_RPM].orEmpty().filter { r ->
            r.value == 0.0 && (TelemetryQueries.valueAt(speed, r.tMs) ?: 0.0) > 10 &&
                speed.any { it.tMs in r.tMs..r.tMs + 3_000 && it.value > 10 }
        }
        if (drops.size < 2) return
        findings += Finding(
            Severity.FIX_SOON, tr("Rotação caiu a zero com o carro andando"),
            tr("O leitor continuou respondendo, com o carro a {0}. Ou o motor apagou, ou o sinal do sensor sumiu.", Units.text(TelemetryQueries.valueAt(speed, drops.first().tMs) ?: 0.0, "km/h")),
            listOf(tr("Conector e fios do sensor de rotação, na capa do câmbio"), tr("Sensor de rotação (CKP): pode falhar só quente, sem gravar código")),
        )
    }

    private fun charging(rows: List<Row>, levels: AlertThresholds, findings: MutableList<Finding>, fine: MutableList<String>, unanswered: MutableList<String>) {
        val read = rows.filter { it.volts != null && it.runningFor > 30 }
        if (read.size < MIN_SECONDS) {
            unanswered += tr("Bateria e alternador: sem leitura suficiente com o motor ligado.")
            return
        }
        val low = read.count { it.volts!! < levels.chargingLowV }
        val high = read.count { it.volts!! > levels.chargingHighV }
        val average = read.mean { it.volts }!!
        val belts = listOf(tr("Correia de acessórios: tensão e desgaste"), tr("Polos da bateria e cabo do alternador: aperto e sujeira"), tr("Aterramento do motor"))
        when {
            low >= MIN_SECONDS -> findings += Finding(
                Severity.FIX_SOON, tr("Alternador carregando pouco"),
                tr("Com o motor ligado, a tensão ficou abaixo de {0} V por {1} segundos. Mínima: {2} V.", f(levels.chargingLowV, 1), low, f(read.minOf { it.volts!! }, 1)),
                belts + listOf(tr("Alternador"), tr("Bateria")), direct = true,
            )
            high >= 5 -> findings += Finding(
                Severity.FIX_SOON, tr("Tensão de carga alta demais"), tr("A tensão chegou a {0} V.", f(read.maxOf { it.volts!! }, 1)),
                listOf(tr("Medir com multímetro nos polos da bateria"), tr("Conexões do alternador"), tr("Controle de carga, no módulo do motor, e alternador")), direct = true,
            )
            else -> fine += tr("Carga da bateria, em média {0} V", f(average, 1))
        }
    }

    /** Average trims with a warm engine in closed loop, the only time they mean anything: at idle and moving. */
    internal fun trims(rows: List<Row>): Pair<Double?, Double?> {
        val warm = rows.filter { it.warm && it.closedLoop && it.trim != null }
        fun average(r: List<Row>) = if (r.size >= MIN_SECONDS) r.mean { it.trim } else null
        return average(warm.filter { it.regime == Regime.IDLE }) to average(warm.filter { it.speed > 30 && it.regime != Regime.DECEL })
    }

    /** What to keep as this car's normal, or null when the trip does not say enough. */
    fun baseline(tripId: Long, series: Map<Int, List<Point>>, endMs: Int, engine: EngineState = EngineState()): Reference? {
        val rows = rows(series, endMs)
        val (idle, moving) = trims(rows)
        // Without trims a trip on the factory module says too little; on a programmable one they mean nothing.
        val usable = if (engine.control == EngineControl.FACTORY) idle != null || moving != null else rows.count { it.warm } >= WARM_REFERENCE_S
        return if (usable) Reference(tripId, idle, moving, regimes(rows.filter { it.warm })) else null
    }

    private fun mixture(rows: List<Row>, baseline: Reference?, findings: MutableList<Finding>, fine: MutableList<String>, unanswered: MutableList<String>) {
        val (a, b) = trims(rows)
        if (a == null && b == null) {
            unanswered += tr("Mistura de combustível: faltou motor quente ou o carro não informa o ajuste.")
            return
        }
        val normal = listOfNotNull(baseline?.idle?.let { tr("{0} % parado", signed(it)) }, baseline?.moving?.let { tr("{0} % andando", signed(it)) })
        val evidence = tr("Ajuste de combustível: ") + listOfNotNull(
            a?.let { tr("{0} % parado", signed(it)) }, b?.let { tr("{0} % andando", signed(it)) },
        ).joinToString(tr(" e ")) + (if (normal.isEmpty()) "" else tr(" (normal deste carro: {0})", normal.joinToString(tr(" e ")))) + "."

        fun high(v: Double?, usual: Double?) = v != null && if (usual != null) v - usual >= TRIM_RISE else v >= TRIM_LIMIT_UNKNOWN
        fun low(v: Double?, usual: Double?) = v != null && v - (usual ?: 0.0) <= -TRIM_RISE
        // A leak or a weak pump shows in one situation only; ethanol raises both alike.
        val gap = if (a != null && b != null) (a - (baseline?.idle ?: 0.0)) - (b - (baseline?.moving ?: 0.0)) else 0.0
        val leanIdle = high(a, baseline?.idle) || (gap >= TRIM_GAP && a!! > 0)
        val leanMoving = high(b, baseline?.moving) || (gap <= -TRIM_GAP && b!! > 0)
        val rich = low(a, baseline?.idle) || low(b, baseline?.moving)
        when {
            leanIdle && b != null && !leanMoving -> findings += Finding(
                Severity.FIX_SOON, tr("Mistura pobre em marcha lenta"), tr("{0} O módulo põe combustível a mais só parado, o que lembra entrada falsa de ar.", evidence),
                listOf(tr("Mangueiras de vácuo ressecadas ou soltas"), tr("Junta do coletor de admissão"), tr("Base do corpo de borboleta"), tr("Coletor de escape trincado: chiado com o motor frio e fuligem")),
            )
            leanMoving && a != null && !leanIdle -> findings += Finding(
                Severity.FIX_SOON, tr("Mistura pobre com o carro andando"), tr("{0} O módulo põe combustível a mais sob carga, o que lembra falta de combustível.", evidence),
                listOf(tr("Filtro de combustível"), tr("Pressão da bomba com manômetro (manual: 49 psi, mais ou menos 5)"), tr("Bicos injetores sujos"), tr("Sensor MAP")),
            )
            leanIdle || leanMoving -> findings += Finding(
                Severity.FIX_SOON, tr("Mistura pobre"), tr("{0} O módulo está pondo combustível a mais.", evidence),
                DtcTable.describe("P0171").checks,
            )
            rich -> findings += Finding(
                Severity.FIX_SOON, tr("Mistura rica"), tr("{0} O módulo está tirando combustível.", evidence),
                DtcTable.describe("P0172").checks,
            )
            baseline == null && maxOf(a ?: 0.0, b ?: 0.0) >= TRIM_RISE ->
                unanswered += tr("{0} Pode ser só o etanol da gasolina. Com o carro bom, marque uma viagem como o normal dele para comparar.", evidence)
            else -> fine += evidence.removeSuffix(".")
        }
    }

    /** Just after stopping the engine is still settling; just before pulling away the driver is already on the pedal. */
    internal fun settledIdle(rows: List<Row>): List<Row> = rows.filterIndexed { i, r -> r.warm && (i - 5..i + 5).all { rows.getOrNull(it)?.regime == Regime.IDLE } }

    private fun idle(rows: List<Row>, baseline: Reference?, engine: EngineState, findings: MutableList<Finding>, fine: MutableList<String>, unanswered: MutableList<String>) {
        val idle = settledIdle(rows)
        if (idle.size < MIN_SECONDS) {
            unanswered += tr("Marcha lenta: deixe o motor quente ligado, parado, por uns 2 minutos.")
            return
        }
        val rpm = idle.mean { it.rpm }!!
        val spread = sqrt(idle.sumOf { (it.rpm - rpm) * (it.rpm - rpm) } / idle.size)
        val air = listOf(tr("Entrada falsa de ar: mangueiras de vácuo e junta do coletor"), tr("Corpo de borboleta e motor de passo (IAC) sujos"))
        val before = findings.size
        when {
            rpm > IDLE_HIGH_RPM -> findings += Finding(
                Severity.WATCH, tr("Marcha lenta alta"), tr("Média de {0} rpm com o motor quente. O ar-condicionado ligado também sobe um pouco a rotação.", f(rpm)),
                air + listOf(tr("Cabo do acelerador preso"), tr("Sensor TPS")),
            )
            rpm < IDLE_LOW_RPM -> findings += Finding(
                Severity.WATCH, tr("Marcha lenta baixa"), tr("Média de {0} rpm com o motor quente.", f(rpm)),
                listOf(tr("Corpo de borboleta e motor de passo (IAC) sujos"), tr("Velas, cabos, tampa e rotor"), tr("Entrada falsa de ar")),
            )
            spread > IDLE_SPREAD_RPM -> findings += Finding(
                Severity.WATCH, tr("Marcha lenta oscilando"), tr("A rotação varia cerca de {0} rpm em torno de {1} rpm.", f(spread), f(rpm)),
                air + listOf(tr("Velas, cabos, tampa e rotor")),
            )
        }
        val map = idle.mean { it.map }
        // A changed engine may idle at another pressure; its own marked trip is the better measure.
        val usual = baseline?.regimes?.firstOrNull { it.regime == Regime.IDLE }?.mapKpa?.takeIf { engine.setup != EngineSetup.STOCK }
        if (map != null && map < IDLE_MAP_LOW_KPA) {
            findings += Finding(
                Severity.WATCH, tr("Pressão do coletor baixa demais em marcha lenta"), tr("Ela marca {0}. Um motor 4.0 saudável costuma ficar entre {1} e {2} ao nível do mar.", kpa(map), Units.number(30.0, "kPa"), kpa(44.0)),
                listOf(tr("Sensor MAP trocado por um de 2 bar sem recalibrar o módulo: ele marca cerca da metade"), tr("Sensor MAP e seu conector")),
            )
        }
        if (map != null && map > (usual?.plus(IDLE_MAP_RISE_KPA) ?: IDLE_MAP_HIGH_KPA)) {
            findings += Finding(
                Severity.WATCH, tr("Vácuo baixo em marcha lenta"), tr("Pressão do coletor em {0}. {1}", kpa(map), usual?.let { tr("Neste carro, com esta preparação, o normal é {0}.", kpa(it)) } ?: tr("Um motor 4.0 saudável costuma ficar entre {0} e {1} ao nível do mar.", Units.number(30.0, "kPa"), kpa(44.0))),
                listOf(tr("Entrada falsa de ar"), tr("Sensor MAP e sua mangueira"), tr("Escapamento ou catalisador entupido"), tr("Compressão dos cilindros")),
            )
        }
        val throttle = idle.mean { it.throttle }
        if (throttle != null && throttle !in IDLE_THROTTLE) {
            findings += Finding(
                Severity.WATCH, tr("Sensor de posição da borboleta fora do normal"), tr("Parado, ele marca {0} %. O esperado é de 5 a 19 %.", f(throttle)),
                listOf(tr("Cabo do acelerador e batente da borboleta"), tr("Conector e fios do TPS"), tr("Sensor TPS")),
            )
        }
        if (findings.size == before) fine += tr("Marcha lenta estável em {0} rpm", f(rpm))
    }

    private fun oxygenSensor(points: List<Point>, rows: List<Row>, findings: MutableList<Finding>, fine: MutableList<String>, unanswered: MutableList<String>) {
        val warmSeconds = rows.count { it.warm }
        val firstWarmMs = (rows.firstOrNull { it.warm }?.tMs ?: 0) + 60_000
        val warm = points.filter { it.tMs >= firstWarmMs }
        if (warmSeconds < 120 || warm.size < 10) {
            unanswered += tr("Sonda lambda: precisa de pelo menos 2 minutos com o motor quente.")
            return
        }
        val sorted = warm.map { it.value }.sorted()
        // Ends trimmed, so one odd reading does not make a dead sensor look alive.
        val low = sorted[sorted.size / 20]
        val high = sorted[sorted.size - 1 - sorted.size / 20]
        if (high - low < O2_MIN_SWING_V) {
            findings += Finding(
                Severity.WATCH, tr("Sonda lambda dianteira parada"), tr("Com o motor quente, ela ficou entre {0} e {1} V. O normal é subir e descer sem parar.", f(low, 2), f(high, 2)),
                DtcTable.describe("P0133").checks,
            )
        } else {
            fine += tr("Sonda lambda dianteira variando entre {0} e {1} V", f(low, 2), f(high, 2))
        }
    }

    /** With the pedal down the mixture should be rich. The narrow sensor tells rich from lean, and nothing more. */
    private fun fullLoad(points: List<Point>, rows: List<Row>, engine: EngineState, findings: MutableList<Finding>, fine: MutableList<String>) {
        val loaded = rows.filter { it.warm && !it.closedLoop && it.rpm > 1_500 && (it.map ?: 0.0) >= LOADED_KPA }.map { it.tMs / 1_000 }.toSet()
        // The signals are read in turns, seconds apart. The load must still hold some seconds after the sensor's
        // reading, or a reading from a foot already lifted would be taken for a lean engine under load.
        val volts = points.filter { p -> (p.tMs / 1_000).let { s -> (s - 1..s + LOAD_SETTLE_S).all { it in loaded } } }.map { it.value }.sorted()
        if (volts.size < 4) return
        val middle = volts[volts.size / 2]
        if (middle < 0.45) {
            val boosted = engine.setup == EngineSetup.TURBO
            findings += Finding(
                if (boosted) Severity.STOP else Severity.FIX_SOON, tr("Sonda marcando mistura pobre com o pé embaixo"),
                tr("Com o motor em carga alta, a sonda ficou em {0} V. O esperado é acima de 0,8 V.", f(middle, 2)) + if (boosted) tr(" Com turbo, mistura pobre pode furar pistão.") else "",
                listOf(tr("Medir com sonda de banda larga antes de acelerar de novo"), tr("Pressão da bomba com manômetro, em carga"), tr("Filtro de combustível"), tr("Vazão dos bicos injetores"), tr("Furo no escapamento antes da sonda")),
            )
        } else if (middle > 0.7) {
            fine += tr("Sonda marca mistura rica com o pé embaixo ({0} V)", f(middle, 2))
        }
    }

    private fun turbo(rows: List<Row>, engine: EngineState, findings: MutableList<Finding>, fine: MutableList<String>, unanswered: MutableList<String>) {
        val max = rows.mapNotNull { it.map }.maxOrNull()
        when {
            max == null -> unanswered += tr("Pressão do turbo: o carro não informou a pressão do coletor.")
            !engine.boostSensor -> unanswered += tr("Pressão do turbo: o sensor original para perto de 1 bar e marcou no máximo {0}. Use um relógio de pressão.", kpa(max))
            max < BOOST_KPA -> unanswered += tr("Pressão do turbo: o sensor marcou no máximo {0}, sem pressão positiva nesta viagem.", kpa(max))
            else -> {
                val boost = max - ATMOSPHERE_KPA
                val text = tr("Pico lido de {0} bar ({1} psi), contando do nível do mar. Picos rápidos podem escapar entre duas leituras.", f(boost / 100, 2), f(boost / 6.895))
                if (boost > BOOST_LIMIT_KPA) {
                    findings += Finding(
                        Severity.FIX_SOON, tr("Pressão de turbo alta para o motor original"), tr("{0} Donos de 4.0 sem reforço interno relatam junta de cabeçote queimada acima de uns 8 psi.", text),
                        listOf(tr("Conferir com um relógio de pressão"), tr("Mangueira e mola da válvula de alívio (wastegate)"), tr("Ajuste do controlador de pressão")),
                    )
                } else {
                    fine += text
                }
            }
        }
        val air = rows.filter { it.speed > 40 && it.iat != null }
        val hot = air.filter { it.iat!! >= INTAKE_HOT_C }
        when {
            air.size < MIN_SECONDS -> unanswered += tr("Ar de admissão: faltou leitura com o carro acima de {0}.", Units.text(40.0, "km/h"))
            hot.size >= MIN_SECONDS -> findings += Finding(
                Severity.FIX_SOON, tr("Ar de admissão quente demais"), tr("Andando, ele chegou a {0}. Ar quente aumenta o risco de batida de pino.", c(hot.maxOf { it.iat!! })),
                listOf(tr("Intercooler sujo, tapado ou sem ar"), tr("Mangueira solta ou furada entre o turbo e o motor"), tr("Proteção de calor do turbo e do escapamento"), tr("Pressão do turbo alta demais")),
            )
            else -> fine += tr("Ar de admissão até {0} andando", c(air.maxOf { it.iat!! }))
        }
        if (engine.control == EngineControl.FACTORY) {
            unanswered += tr("Mistura com o turbo empurrando: a sonda original só diz rico ou pobre. Para saber quanto, é preciso sonda de banda larga.")
        }
        unanswered += tr("Batida de pino: o app não recebe nenhum sinal dela.")
        if (!engine.boostSensor) unanswered += tr("Consumo estimado: com pressão de turbo, ele sai menor que o real. Vale o medido no tanque.")
    }

    /** The thermostat holds the coolant steady, so a clear rise against the original engine deserves a look. */
    private fun hotterThanOriginal(now: List<RegimeStats>, before: List<RegimeStats>, findings: MutableList<Finding>) {
        val hotter = now.mapNotNull { n ->
            val b = before.firstOrNull { it.regime == n.regime } ?: return@mapNotNull null
            val rise = (n.warmCoolantC ?: return@mapNotNull null) - (b.coolantC ?: return@mapNotNull null)
            if (n.seconds >= 60 && b.seconds >= 60 && rise >= HOTTER_C) tr("{0}, de {1} para {2}", n.regime.label.replaceFirstChar { it.lowercase() }, Units.number(b.coolantC, "°C"), c(n.warmCoolantC)) else null
        }
        if (hotter.isEmpty()) return
        findings += Finding(
            Severity.WATCH, tr("Água mais quente que no motor original"), tr("Médias com o motor quente: {0}. Um dia mais quente explica só parte disso.", hotter.joinToString("; ")),
            listOf(tr("Nível do arrefecimento, só com o motor frio"), tr("Ar chegando ao radiador, com o intercooler na frente"), tr("Ventoinha elétrica e embreagem da hélice"), tr("Radiador")),
        )
    }

    private fun speedometer(rows: List<Row>, findings: MutableList<Finding>, fine: MutableList<String>, unanswered: MutableList<String>) {
        val both = rows.filter { it.gpsSpeed != null && it.gpsSpeed > 30 && it.speed > 10 && it.regime != Regime.DECEL }
        if (both.size < 60) {
            unanswered += tr("Velocidade: precisa de GPS e de 1 minuto acima de {0}.", Units.text(30.0, "km/h"))
            return
        }
        val ratio = both.sumOf { it.speed } / both.sumOf { it.gpsSpeed!! }
        if (abs(ratio - 1) > SPEED_ERROR) {
            findings += Finding(
                Severity.WATCH, tr("Velocidade diferente do GPS"),
                tr("O carro informa {0} % a {1} que o GPS. Isso muda também a quilometragem e o consumo calculados.", f(abs(ratio - 1) * 100), if (ratio > 1) tr("mais") else tr("menos")),
                listOf(tr("Medida dos pneus diferente da original"), tr("Engrenagem do sensor de velocidade"), tr("Relação do diferencial trocada")), direct = true,
            )
        } else {
            fine += tr("Velocidade de acordo com o GPS")
        }
    }

    private fun List<Row>.mean(value: (Row) -> Double?): Double? = mapNotNull(value).takeIf { it.isNotEmpty() }?.average()

    private fun c(celsius: Double) = Units.text(celsius, "°C")

    private fun kpa(v: Double) = Units.text(v, "kPa")

    private fun f(v: Double, decimals: Int = 0) = "%.${decimals}f".format(v)

    private fun signed(v: Double) = "%+.0f".format(v)
}

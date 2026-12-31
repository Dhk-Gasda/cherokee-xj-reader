package com.example.agenticcar.checkup

import com.example.agenticcar.data.EngineControl
import com.example.agenticcar.data.EngineSetup
import com.example.agenticcar.data.EngineState
import com.example.agenticcar.data.recording.BlockCodec.Point
import com.example.agenticcar.protocol.mcp.TelemetryQueries
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.text.Units
import com.example.agenticcar.text.tr
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the engine did in one band of rpm with the pedal down: the middle value of each signal, not the average. */
data class BandStats(val seconds: Int, val mapKpa: Double?, val oxygenV: Double?, val timingDeg: Double?)

/** One band of rpm in both trips; null when that trip was not driven there long enough. */
data class Band(val fromRpm: Int, val toRpm: Int, val before: BandStats?, val after: BandStats?) {
    val shared get() = before != null && after != null
}

enum class Trend { BETTER, WORSE, SAME }

data class Change(val trend: Trend, val title: String, val evidence: String)

enum class Verdict {
    BETTER,
    /** Better, and something is still wrong. */
    BETTER_NOT_DONE,
    MIXED,
    SAME,
    WORSE,
    UNKNOWN;

    val label: String
        get() = when (this) {
            BETTER -> tr("Melhorou no que deu para medir")
            BETTER_NOT_DONE -> tr("Melhorou, mas ainda falta")
            MIXED -> tr("Uma parte melhorou e outra piorou")
            SAME -> tr("Nada mudou de forma clara")
            WORSE -> tr("Piorou")
            UNKNOWN -> tr("Estas viagens não bastam para comparar")
        }
}

data class ComparisonReport(
    val verdict: Verdict,
    /** With the pedal down only. An average of the whole trip hides a fault that shows under load. */
    val bands: List<Band>,
    /** Seconds with the pedal down, settled, in each trip. */
    val secondsBefore: Int,
    val secondsAfter: Int,
    val changes: List<Change>,
    /** Seen before, checked again after, and not there. */
    val gone: List<Finding>,
    val still: List<Finding>,
    val new: List<Finding>,
    /** Seen before, and the later trip could not tell whether it is still there. */
    val unsure: List<Finding>,
    /** Where to look next, or null when the later trip shows no suspect. */
    val suspect: Finding?,
    val test: String?,
    /** What is left to do or to measure. */
    val remaining: List<String>,
    /** Differences between the trips that change the figures by themselves. */
    val notes: List<String>,
    val regimesBefore: List<RegimeStats>,
    val regimesAfter: List<RegimeStats>,
)

/** One of the two trips, already checked on its own. */
class ComparedTrip(val series: Map<Int, List<Point>>, val endMs: Int, val report: CheckupReport, val engine: EngineState = EngineState())

/** Sets the trip after a repair against the one before it. */
object Comparison {
    val SIGNALS = (Checkup.SIGNALS + PidCatalog.ID_TIMING_ADVANCE).distinct()

    private const val O2 = 0x14
    /** The 4.0 marks about 12 to 19 % at rest and well over this with the pedal down. */
    private const val PEDAL_DOWN_PCT = 60.0
    private const val PEDAL_DOWN_KPA = 88.0
    /** The signals come in turns, seconds apart: until all were read again they still tell the moment before. */
    private const val SETTLE_BEFORE_S = 3
    private const val SETTLE_AFTER_S = 2
    private const val MIN_BAND_S = 3
    private const val NARROW_RPM = 250
    private const val WIDE_RPM = 500
    private const val LEAN_V = 0.45
    private const val RICH_V = 0.7
    private const val MAP_STEP_KPA = 4.0
    /** Between the outside air and the manifold with the pedal down. */
    private const val STARVED_KPA = 10.0
    private const val KEY_ON_POINTS = 1
    private const val HOTTER_AIR_C = 10.0
    private const val MIN_SECONDS = 20
    private const val UNKNOWN_TRIM_SLACK = 10.0
    private const val KNOWN_TRIM_SLACK = 4.0

    private class Second(val rpm: Double, val map: Double?, val oxygen: Double?, val timing: Double?)

    fun run(before: ComparedTrip, after: ComparedTrip, normal: Reference? = null): ComparisonReport {
        val byThrottle = loaded(before, true) to loaded(after, true)
        // The same rule for both trips. The pedal comes first: a choked engine never reaches the pressure.
        val (a, b) = if (byThrottle.first.isNotEmpty() && byThrottle.second.isNotEmpty()) byThrottle else {
            val byPressure = loaded(before, false) to loaded(after, false)
            if (byPressure.first.isNotEmpty() && byPressure.second.isNotEmpty()) byPressure
            else if (byThrottle.first.size + byThrottle.second.size > 0) byThrottle else byPressure
        }
        val bands = bands(a, b, NARROW_RPM).let { narrow -> if (narrow.count { it.shared } >= 2) narrow else bands(a, b, WIDE_RPM).takeIf { w -> w.any { it.shared } } ?: narrow }
        val shared = bands.filter { it.shared }

        val sameEngine = before.engine == after.engine
        val factory = before.engine.control == EngineControl.FACTORY && after.engine.control == EngineControl.FACTORY
        val changes = ArrayList<Change>()
        if (sameEngine && before.engine.setup != EngineSetup.TURBO) pressure(shared)?.let { changes += it }
        if (factory) oxygen(shared)?.let { changes += it }
        val x = Checkup.rows(before.series, before.endMs)
        val y = Checkup.rows(after.series, after.endMs)
        if (factory && sameEngine) trims(x, y, normal, changes)
        steady(x, y, sameEngine, changes)

        val now = after.report.findings.toMutableList()
        if (after.engine.setup != EngineSetup.TURBO) starved(after, b)?.let { now += it }
        val earlier = before.report.findings.toMutableList()
        if (before.engine.setup != EngineSetup.TURBO) starved(before, a)?.let { earlier += it }
        val nowTitles = now.map { it.title }.toSet()
        val earlierTitles = earlier.map { it.title }.toSet()
        val airJudged = outsideAir(after) != null && b.isNotEmpty()
        val (gone, unsure) = earlier.filter { it.title !in nowTitles }.partition { if (it.area == Area.FULL_LOAD_AIR) airJudged else it.area in after.report.judged }
        val still = now.filter { it.title in earlierTitles }
        // A fault the first trip had no way to see is not a new fault.
        val new = now.filter { it.title !in earlierTitles }

        val better = changes.any { it.trend == Trend.BETTER } || gone.isNotEmpty()
        val worse = changes.any { it.trend == Trend.WORSE } || new.any { it.area in before.report.judged }
        val verdict = when {
            better && worse -> Verdict.MIXED
            better -> if (now.isEmpty() && unsure.isEmpty()) Verdict.BETTER else Verdict.BETTER_NOT_DONE
            worse -> Verdict.WORSE
            changes.isEmpty() && still.isEmpty() -> Verdict.UNKNOWN
            else -> Verdict.SAME
        }
        val suspect = now.minByOrNull { it.severity } ?: unsure.minByOrNull { it.severity }
        return ComparisonReport(
            verdict, bands, a.size, b.size, changes, gone, still, new, unsure, suspect, suspect?.let(SimpleTest::of),
            remaining(shared, a.size, b.size, still, new, unsure, after, before.report), notes(before, after, x, y), before.report.regimes, after.report.regimes,
        )
    }

    /** The seconds driven with the pedal down for long enough that every signal was read again. */
    private fun loaded(trip: ComparedTrip, byThrottle: Boolean): List<Second> {
        val s = trip.series
        fun at(id: Int, second: Int) = s[id]?.let { TelemetryQueries.valueAt(it, second * 1_000) }
        val last = trip.endMs / 1_000
        val down = BooleanArray(last + 1) { i ->
            (at(PidCatalog.ID_RPM, i) ?: 0.0) > 1_000 &&
                if (byThrottle) (at(PidCatalog.ID_THROTTLE, i) ?: 0.0) >= PEDAL_DOWN_PCT else (at(PidCatalog.ID_INTAKE_MAP, i) ?: 0.0) >= PEDAL_DOWN_KPA
        }
        return (SETTLE_BEFORE_S..last - SETTLE_AFTER_S).filter { i -> (i - SETTLE_BEFORE_S..i + SETTLE_AFTER_S).all { down[it] } }
            // A cold engine is fed on purpose with another mixture.
            .filter { (at(PidCatalog.ID_COOLANT, it) ?: Checkup.WARM_C) >= Checkup.WARM_C }
            .map { Second(at(PidCatalog.ID_RPM, it)!!, at(PidCatalog.ID_INTAKE_MAP, it), at(O2, it), at(PidCatalog.ID_TIMING_ADVANCE, it)) }
    }

    private fun bands(a: List<Second>, b: List<Second>, width: Int): List<Band> {
        fun split(s: List<Second>) = s.groupBy { (it.rpm / width).toInt() }.filterValues { it.size >= MIN_BAND_S }.mapValues { (_, r) ->
            BandStats(r.size, r.mapNotNull { it.map }.median(), r.mapNotNull { it.oxygen }.median(), r.mapNotNull { it.timing }.median())
        }
        val x = split(a)
        val y = split(b)
        return (x.keys + y.keys).sorted().map { Band(it * width, (it + 1) * width, x[it], y[it]) }
    }

    private fun List<Double>.median(): Double? = if (isEmpty()) null else sorted().let { (it[(size - 1) / 2] + it[size / 2]) / 2 }

    /** The middle of the bands that both trips have, so a trip driven at higher rpm does not win by that alone. */
    private fun both(shared: List<Band>, value: (BandStats) -> Double?): Pair<Double, Double>? {
        val pairs = shared.mapNotNull { b -> value(b.before!!)?.let { x -> value(b.after!!)?.let { y -> x to y } } }
        return if (pairs.isEmpty()) null else pairs.map { it.first }.median()!! to pairs.map { it.second }.median()!!
    }

    private fun change(trend: Trend, title: String, before: String, after: String) = Change(trend, title, tr("Antes: {0}. Depois: {1}.", before, after))

    private fun pressure(shared: List<Band>): Change? {
        val (x, y) = both(shared) { it.mapKpa } ?: return null
        val trend = if (y - x >= MAP_STEP_KPA) Trend.BETTER else if (x - y >= MAP_STEP_KPA) Trend.WORSE else Trend.SAME
        return change(trend, tr("Pressão do ar no motor com o pé embaixo"), Units.text(x, "kPa"), Units.text(y, "kPa"))
    }

    private fun oxygen(shared: List<Band>): Change? {
        val (x, y) = both(shared) { it.oxygenV } ?: return null
        fun state(v: Double) = if (v < LEAN_V) 0 else if (v <= RICH_V) 1 else 2
        fun word(v: Double) = number(v, 2) + " V (" + when (state(v)) { 0 -> tr("pobre"); 1 -> tr("no meio"); else -> tr("rica, o certo aqui") } + ")"
        val trend = if (state(y) > state(x)) Trend.BETTER else if (state(y) < state(x)) Trend.WORSE else Trend.SAME
        return change(trend, tr("Mistura com o pé embaixo, pela sonda"), word(x), word(y))
    }

    private fun trims(x: List<Checkup.Row>, y: List<Checkup.Row>, normal: Reference?, into: MutableList<Change>) {
        val before = Checkup.trims(x)
        val after = Checkup.trims(y)
        fun one(title: String, a: Double?, b: Double?, usual: Double?) {
            if (a == null || b == null) return
            // Without this car's normal, ethanol alone explains the first few points.
            val slack = if (usual == null) UNKNOWN_TRIM_SLACK else KNOWN_TRIM_SLACK
            into += judged(title, a, b, (usual ?: 0.0) - slack, (usual ?: 0.0) + slack, 4.0) { "%+.0f %%".format(it) }
        }
        one(tr("Ajuste de combustível parado"), before.first, after.first, normal?.idle)
        one(tr("Ajuste de combustível andando"), before.second, after.second, normal?.moving)
    }

    /** Better when the figure comes closer to [low]..[high] by [step] or more; inside it, any value is as good. */
    private fun judged(title: String, a: Double, b: Double, low: Double, high: Double, step: Double, show: (Double) -> String): Change {
        fun off(v: Double) = if (v < low) low - v else if (v > high) v - high else 0.0
        val gain = off(a) - off(b)
        return change(if (gain >= step) Trend.BETTER else if (gain <= -step) Trend.WORSE else Trend.SAME, title, show(a), show(b))
    }

    private fun steady(x: List<Checkup.Row>, y: List<Checkup.Row>, sameEngine: Boolean, into: MutableList<Change>) {
        fun both(pick: (List<Checkup.Row>) -> List<Double>, sum: (List<Double>) -> Double): Pair<Double, Double>? {
            val a = pick(x)
            val b = pick(y)
            return if (a.size >= MIN_SECONDS && b.size >= MIN_SECONDS) sum(a) to sum(b) else null
        }
        both({ r -> Checkup.settledIdle(r).map { it.rpm } }, { it.average() })?.let { (a, b) ->
            into += judged(tr("Marcha lenta, motor quente"), a, b, 600.0, 900.0, 50.0) { "%.0f rpm".format(it) }
        }
        both({ r -> Checkup.settledIdle(r).map { it.rpm } }, { v -> v.average().let { m -> v.map { abs(it - m) }.average() } })?.let { (a, b) ->
            into += judged(tr("Quanto a marcha lenta varia"), a, b, 0.0, 50.0, 20.0) { "%.0f rpm".format(it) }
        }
        if (sameEngine) both({ r -> Checkup.settledIdle(r).mapNotNull { it.map } }, { it.average() })?.let { (a, b) ->
            into += judged(tr("Pressão do coletor em marcha lenta"), a, b, 23.0, 45.0, 4.0) { Units.text(it, "kPa") }
        }
        both({ r -> r.filter { it.runningFor > 30 }.mapNotNull { it.volts } }, { it.average() })?.let { (a, b) ->
            into += judged(tr("Tensão com o motor ligado"), a, b, 13.2, 15.0, 0.3) { number(it, 1) + " V" }
        }
        // Only a trip that warmed the engine says how hot it gets.
        both({ r -> r.filter { it.warm }.mapNotNull { it.coolant } }, { it.max() })?.let { (a, b) ->
            into += judged(tr("Água, no ponto mais quente"), a, b, 80.0, 108.0, 3.0) { Units.text(it, "°C") }
        }
    }

    /** What the manifold sensor marks with the key on and the engine stopped is the pressure outside. */
    private fun outsideAir(trip: ComparedTrip): Double? {
        val rpm = trip.series[PidCatalog.ID_RPM].orEmpty()
        val still = trip.series[PidCatalog.ID_INTAKE_MAP].orEmpty().filter { p -> TelemetryQueries.valueAt(rpm, p.tMs) == 0.0 && (TelemetryQueries.valueAt(trip.series[PidCatalog.ID_SPEED].orEmpty(), p.tMs) ?: 0.0) < 1 }
        return still.takeIf { it.size >= KEY_ON_POINTS }?.map { it.value }?.median()?.takeIf { it in 60.0..106.0 }
    }

    private fun starved(trip: ComparedTrip, seconds: List<Second>): Finding? {
        val outside = outsideAir(trip) ?: return null
        val inside = seconds.mapNotNull { it.map }.takeIf { it.size >= MIN_BAND_S }?.median() ?: return null
        if (outside - inside < STARVED_KPA) return null
        return Finding(
            Severity.FIX_SOON, tr("Pouco ar no motor com o pé embaixo"),
            tr("O ar de fora marcou {0}, e o coletor não passou de {1} com o pé embaixo.", Units.text(outside, "kPa"), Units.text(inside, "kPa")),
            listOf(tr("Filtro de ar"), tr("Cabo do acelerador: a borboleta precisa abrir toda"), tr("Mangueira de ar dobrada ou esmagada"), tr("Sensor MAP e sua mangueira")),
            area = Area.FULL_LOAD_AIR,
        )
    }

    private fun remaining(shared: List<Band>, before: Int, after: Int, still: List<Finding>, new: List<Finding>, unsure: List<Finding>, trip: ComparedTrip, earlier: CheckupReport) = buildList {
        still.forEach { add(tr("Continua: {0}.", it.title)) }
        new.forEach { add(if (it.area in earlier.judged) tr("Apareceu agora: {0}.", it.title) else tr("Visto agora, e a primeira viagem não tinha como mostrar: {0}.", it.title)) }
        unsure.forEach { add(tr("Falta confirmar se sumiu: {0}. A segunda viagem não mediu isso.", it.title)) }
        if (shared.isEmpty()) {
            add(
                when {
                    before == 0 && after == 0 -> tr("Nenhuma das viagens tem aceleração com o pé embaixo.")
                    before == 0 -> tr("A viagem de antes não tem aceleração com o pé embaixo.")
                    after == 0 -> tr("A viagem de depois não tem aceleração com o pé embaixo.")
                    else -> tr("As duas têm pé embaixo, mas em rotações diferentes.")
                } + " " + tr("Motor quente, em lugar seguro e dentro do limite: três acelerações até o fim do pedal, de uns 10 segundos cada, começando na mesma velocidade.")
            )
        }
        if (Area.IDLE !in trip.report.judged) add(tr("Marcha lenta: deixe o motor quente ligado, parado, por uns 2 minutos."))
        add(tr("A quantidade de ar que entra no motor não é medida: a XJ não tem esse sensor. A pressão do coletor é o mais perto disso."))
    }

    private fun notes(before: ComparedTrip, after: ComparedTrip, x: List<Checkup.Row>, y: List<Checkup.Row>) = buildList {
        if (before.engine != after.engine) add(tr("O motor mudou entre as duas ({0}; {1}), então mistura e pressão não são comparadas.", before.engine.label, after.engine.label))
        fun air(r: List<Checkup.Row>) = r.filter { it.speed > 40 }.mapNotNull { it.iat }.takeIf { it.size >= MIN_SECONDS }?.average()
        val a = air(x)
        val b = air(y)
        if (a != null && b != null && abs(a - b) >= HOTTER_AIR_C) {
            add(tr("O ar que entrava no motor estava a {0} antes e a {1} depois. Só isso já muda um pouco a força.", Units.text(a, "°C"), Units.text(b, "°C")))
        }
        if (before.report.findings.any { it.area == Area.CODES } && Area.CODES in after.report.judged && after.report.findings.none { it.area == Area.CODES }) {
            add(tr("Código que sumiu pode ter sido só apagado. Ele volta se o defeito continuar."))
        }
    }

    private fun number(v: Double, decimals: Int) = "%.${decimals}f".format(v)

    fun rpm(band: Band) = "${band.fromRpm}–${band.toRpm}"

    fun share(value: Double?, unit: String, decimals: Int): String = value?.let { if (unit == "V" || unit == "°") number(it, decimals) else Units.number(it, unit, decimals) } ?: "—"
}

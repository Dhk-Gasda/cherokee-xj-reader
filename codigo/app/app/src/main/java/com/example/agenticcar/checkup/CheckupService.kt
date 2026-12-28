package com.example.agenticcar.checkup

import com.example.agenticcar.text.Texts
import com.example.agenticcar.text.Units
import com.example.agenticcar.text.tr
import com.example.agenticcar.alerts.AlertSettings
import com.example.agenticcar.data.EngineState
import com.example.agenticcar.data.VehicleProfile
import com.example.agenticcar.data.VehicleSettings
import com.example.agenticcar.data.db.TelemetryDao
import com.example.agenticcar.data.db.TripEntity
import com.example.agenticcar.data.recording.BoardTripImporter
import com.example.agenticcar.protocol.mcp.TelemetryQueries
import com.example.agenticcar.protocol.obd.FreezeFrame
import com.example.agenticcar.protocol.sci.ModuleReading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Runs [Checkup] over a stored trip and writes the result out for people and for Claude. */
@Singleton
class CheckupService @Inject constructor(
    private val dao: TelemetryDao,
    private val queries: TelemetryQueries,
    private val settings: AlertSettings,
    private val references: ReferenceStore,
    private val vehicle: VehicleSettings,
) {
    suspend fun trip(id: Long): TripEntity? = dao.trip(id)

    suspend fun check(trip: TripEntity): CheckupReport = withContext(Dispatchers.Default) {
        val end = queries.tripEndMs(trip)
        val engine = EngineState.decode(trip.engineState)
        Checkup.run(
            series = queries.series(trip.id, Checkup.SIGNALS, 0, end + 1),
            endMs = end,
            codes = Codes(trip.dtcStored?.codes(), trip.dtcPending?.codes(), trip.milOn, trip.freezeFrame?.let(FreezeFrame::decode), trip.module?.let(ModuleReading::decode), asked = !BoardTripImporter.fromBoard(trip)),
            levels = settings.thresholds.value,
            // The simulator and the car have nothing to do with each other.
            baseline = references.get(engine)?.takeUnless { trip.simulated },
            engine = engine,
            original = references.get(EngineState())?.takeUnless { trip.simulated || engine == EngineState() },
        )
    }

    /** The trip kept as normal for the engine that [trip] was made with. */
    fun normalTripId(trip: TripEntity): Long? = references.get(EngineState.decode(trip.engineState))?.tripId

    /** Keeps this trip as the normal of the engine it was made with; false when it does not say enough. */
    suspend fun markAsNormal(trip: TripEntity): Boolean = withContext(Dispatchers.Default) {
        val end = queries.tripEndMs(trip)
        val engine = EngineState.decode(trip.engineState)
        val reference = Checkup.baseline(trip.id, queries.series(trip.id, Checkup.SIGNALS, 0, end + 1), end, engine) ?: return@withContext false
        references.save(engine, reference)
        true
    }

    fun text(trip: TripEntity, report: CheckupReport): String = text(trip, report, vehicle.profile.value)

    private fun String.codes() = split(',').filter { it.isNotBlank() }

    companion object {
        fun text(trip: TripEntity, report: CheckupReport, car: VehicleProfile): String = buildString {
            val start = Instant.ofEpochMilli(trip.id).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern(tr("dd/MM/yyyy HH:mm"), Texts.locale))
            appendLine(tr("Check-up: {0}", car.title) + (car.displacementL?.let { tr(", motor {0}", it) } ?: "") + if (trip.simulated) tr(" - DADOS SIMULADOS") else "")
            appendLine(tr("Viagem de {0}, {1}", start, Units.text(trip.distanceKm, "km", 1)))
            appendLine(tr("Motor nesta viagem: {0}", EngineState.decode(trip.engineState).label))
            if (car.notes.isNotBlank()) appendLine(tr("Anotações do dono: {0}", car.notes))
            if (car.year != VehicleProfile.REFERENCE_YEAR) appendLine(tr("Os limites deste check-up são da 4.0 de 1998."))
            appendLine()
            appendLine(if (report.findings.isEmpty()) tr("Nenhum sinal de falha nesta viagem.") else tr("Possíveis falhas:"))
            report.findings.forEachIndexed { i, f ->
                appendLine("${i + 1}. ${f.title}")
                appendLine(tr("   Visto ({0}): {1}", if (f.direct) tr("medido direto") else tr("pista"), f.evidence))
                appendLine(tr("   Conferir, nesta ordem: {0}", f.checks.joinToString("; ")))
            }
            appendLine()
            appendLine(tr("Por situação (tempo; rpm; água; tensão; ajuste de combustível; coletor; ar de admissão):"))
            fun n(v: Double?, d: Int, unit: String) = v?.let { Units.text(it, unit, d) } ?: tr("sem leitura")
            fun list(regimes: List<RegimeStats>) = regimes.forEach { r ->
                appendLine("- ${r.regime.label}: ${r.seconds} s; ${n(r.rpm, 0, "rpm")}; ${n(r.coolantC, 0, "°C")}; ${n(r.volts, 1, "V")}; ${n(r.trimPct, 0, "%")}; ${n(r.mapKpa, 0, "kPa")}; ${n(r.intakeAirC, 0, "°C")}")
            }
            list(report.regimes)
            if (report.original.isNotEmpty()) {
                appendLine()
                appendLine(tr("O mesmo com o motor original, na viagem marcada como normal:"))
                list(report.original)
            }
            if (report.fine.isNotEmpty()) {
                appendLine()
                appendLine(tr("Sem sinal de problema:"))
                report.fine.forEach { appendLine("- $it") }
            }
            if (report.module.isNotEmpty()) {
                appendLine()
                appendLine(tr("Lido direto do módulo do motor, no começo da viagem ou na última leitura:"))
                report.module.forEach { appendLine("- $it") }
            }
            trip.module?.let {
                appendLine()
                appendLine(tr("Leitura bruta da linha própria da Chrysler (10 guardados, 11 pendentes, 2E uma viagem, 14 dados; em hexadecimal): {0}", it))
            }
            appendLine()
            appendLine(tr("Não deu para avaliar:"))
            report.unanswered.forEach { appendLine("- $it") }
            appendLine()
            append(tr("São suspeitas para conferir, não um diagnóstico. Pista quer dizer que outras causas dão o mesmo sinal."))
        }
    }
}

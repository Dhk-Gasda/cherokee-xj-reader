package com.example.agenticcar.ui.checkup

import com.example.agenticcar.text.Texts
import com.example.agenticcar.text.Units
import com.example.agenticcar.text.tr
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.agenticcar.checkup.CheckupReport
import com.example.agenticcar.checkup.CheckupService
import com.example.agenticcar.checkup.Finding
import com.example.agenticcar.checkup.RegimeStats
import com.example.agenticcar.checkup.Severity
import com.example.agenticcar.checkup.SimpleTest
import com.example.agenticcar.checkup.TripComparison
import com.example.agenticcar.data.EngineState
import com.example.agenticcar.data.db.TelemetryDao
import com.example.agenticcar.data.db.TripEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class CheckupUiState(
    val loaded: Boolean = false,
    val trips: List<TripEntity> = emptyList(),
    val trip: TripEntity? = null,
    val report: CheckupReport? = null,
    val error: String? = null,
    /** Trip kept as the car's normal. */
    val normalTripId: Long? = null,
    val normalFailed: Boolean = false,
    /** Set against the chosen trip; null while the screen shows a single one. */
    val comparison: TripComparison? = null,
    val comparisonError: String? = null,
)

@HiltViewModel
class CheckupViewModel @Inject constructor(
    private val dao: TelemetryDao,
    private val service: CheckupService,
) : ViewModel() {
    private val _state = MutableStateFlow(CheckupUiState())
    val state: StateFlow<CheckupUiState> = _state.asStateFlow()

    /** Keeps the chosen trip, or takes the latest; a trip still being recorded is read again. */
    fun refresh() {
        viewModelScope.launch {
            val trips = dao.recentTrips(TRIPS).filter { (it.endedAt ?: it.updatedAt) - it.id >= MIN_TRIP_MS }
            val chosen = trips.firstOrNull { it.id == _state.value.trip?.id } ?: trips.firstOrNull()
            _state.update { it.copy(loaded = true, trips = trips) }
            chosen?.let { check(it) }
        }
    }

    fun select(trip: TripEntity) {
        viewModelScope.launch { check(trip) }
    }

    fun text(trip: TripEntity, report: CheckupReport) = service.text(trip, report)

    fun text(comparison: TripComparison) = service.text(comparison)

    fun compare(trip: TripEntity, other: TripEntity) {
        viewModelScope.launch {
            val result = runCatching { service.compare(trip, other) }
            // Another trip may have been chosen meanwhile.
            _state.update { if (it.trip?.id != trip.id) it else it.copy(comparison = result.getOrNull(), comparisonError = result.exceptionOrNull()?.message) }
        }
    }

    fun closeComparison() = _state.update { it.copy(comparison = null, comparisonError = null) }

    private suspend fun check(trip: TripEntity) {
        val result = runCatching { service.check(trip) }
        // Coming back to the screen reads the same trip again; what was being compared stays.
        val same = _state.value.trip?.id == trip.id
        _state.update { it.copy(comparison = it.comparison?.takeIf { same }, comparisonError = null, trip = trip, report = result.getOrNull(), error = result.exceptionOrNull()?.message, normalTripId = service.normalTripId(trip), normalFailed = false) }
    }

    fun markAsNormal(trip: TripEntity) {
        viewModelScope.launch {
            val done = service.markAsNormal(trip)
            check(trip)
            _state.update { it.copy(normalFailed = !done) }
        }
    }

    private companion object {
        const val TRIPS = 30
        const val MIN_TRIP_MS = 30_000L
    }
}

private val dayTime get() = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Texts.locale)

internal fun TripEntity.title(): String =
    Instant.ofEpochMilli(id).atZone(ZoneId.systemDefault()).format(dayTime) +
        (EngineState.decode(engineState).takeIf { it != EngineState() }?.let { ", ${it.setup.label.lowercase()}" } ?: "") + if (simulated) tr(" (simulada)") else ""

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckupRoute(modifier: Modifier = Modifier, viewModel: CheckupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    Scaffold(modifier.fillMaxSize(), topBar = { TopAppBar(title = { Text(tr("Check-up")) }) }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val trip = state.trip
            val report = state.report
            when {
                !state.loaded -> Unit
                trip == null -> Text(
                    tr("O check-up lê uma viagem gravada e aponta possíveis falhas. Conecte o leitor, rode uns 15 minutos e volte aqui. ") +
                        tr("Deixe também o motor quente ligado, parado, por 2 minutos."),
                    style = MaterialTheme.typography.bodyLarge,
                )
                else -> {
                    TripChooser(state.trips, trip, viewModel::select)
                    state.error?.let { Text(tr("Não consegui ler esta viagem: {0}", it), color = MaterialTheme.colorScheme.error) }
                    val comparison = state.comparison
                    val others = state.trips.filter { it.id != trip.id && it.simulated == trip.simulated }
                    if (others.isNotEmpty()) CompareChooser(others, state.comparisonError) { viewModel.compare(trip, it) }
                    if (comparison != null) {
                        ComparisonView(comparison)
                        Button(onClick = { shareText(context, viewModel.text(comparison)) }) { Text(tr("Enviar a comparação ao Claude")) }
                        OutlinedButton(onClick = viewModel::closeComparison) { Text(tr("Voltar ao check-up da viagem")) }
                    } else if (report != null) {
                        Report(report)
                        Button(onClick = { shareText(context, viewModel.text(trip, report)) }) { Text(tr("Enviar ao Claude")) }
                        if (!trip.simulated) NormalTrip(EngineState.decode(trip.engineState), trip.id == state.normalTripId, state.normalFailed) { viewModel.markAsNormal(trip) }
                    }
                }
            }
        }
    }
}

/** Lets the car be compared with itself, because Brazilian petrol shifts the fuel trims of a healthy one. */
@Composable
private fun NormalTrip(engine: EngineState, isNormal: Boolean, failed: Boolean, onMark: () -> Unit) {
    if (isNormal) {
        Text(tr("Esta viagem é o normal do carro (motor {0}).", engine.label), style = MaterialTheme.typography.bodyMedium)
        return
    }
    OutlinedButton(onClick = onMark) { Text(tr("O carro estava bom: usar como normal")) }
    Text(
        if (failed) tr("Esta viagem não tem dados suficientes para servir de normal. Rode mais, com o motor quente.") else if (engine == EngineState()) tr("O app compara as próximas viagens com esta, também depois de um turbo ou outra modificação.") else tr("O app compara com esta as próximas viagens com o motor assim."),
        style = MaterialTheme.typography.bodySmall,
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, tr("Check-up")))
}

@Composable
private fun TripChooser(trips: List<TripEntity>, selected: TripEntity, onSelect: (TripEntity) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text(tr("Viagem: {0}  ▾", selected.title())) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            trips.forEach { trip ->
                DropdownMenuItem(
                    text = { Text("${trip.title()} · ${Units.text(trip.distanceKm, "km", 1)}") },
                    onClick = {
                        onSelect(trip)
                        open = false
                    },
                )
            }
        }
    }
}

/** The trip before the repair, or after it: the older one is taken as the "before". */
@Composable
private fun CompareChooser(trips: List<TripEntity>, error: String?, onSelect: (TripEntity) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text(tr("Antes e depois: comparar com…")) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            trips.forEach { trip ->
                DropdownMenuItem(
                    text = { Text("${trip.title()} · ${Units.text(trip.distanceKm, "km", 1)}") },
                    onClick = {
                        onSelect(trip)
                        open = false
                    },
                )
            }
        }
    }
    error?.let { Text(tr("Não consegui comparar: {0}", it), color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun Report(report: CheckupReport) {
    Text(
        when (report.findings.size) {
            0 -> tr("Nenhum sinal de falha nesta viagem")
            1 -> tr("1 possível falha")
            else -> tr("{0} possíveis falhas", report.findings.size)
        },
        style = MaterialTheme.typography.headlineSmall,
    )
    report.findings.forEach { FindingCard(it) }
    if (report.fine.isNotEmpty()) ListCard(tr("Sem sinal de problema"), report.fine)
    ListCard(tr("Não deu para avaliar"), report.unanswered)
    if (report.module.isNotEmpty()) ListCard(tr("Lido direto do módulo do motor"), report.module)
    if (report.regimes.isNotEmpty()) RegimeCard(tr("Médias por situação"), report.regimes)
    if (report.original.isNotEmpty()) RegimeCard(tr("O mesmo com o motor original"), report.original)
    Text(
        tr("São suspeitas para conferir, não um diagnóstico. “Pista” quer dizer que outras causas dão o mesmo sinal."),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun FindingCard(finding: Finding) {
    val scheme = MaterialTheme.colorScheme
    val urgent = finding.severity == Severity.STOP
    Card(
        Modifier.fillMaxWidth(),
        colors = if (urgent) CardDefaults.cardColors(containerColor = scheme.errorContainer, contentColor = scheme.onErrorContainer) else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                when (finding.severity) {
                    Severity.STOP -> tr("Não rode antes de resolver")
                    Severity.FIX_SOON -> tr("Corrigir logo")
                    Severity.WATCH -> tr("Acompanhar")
                } + if (finding.direct) tr(" · medido direto") else tr(" · pista"),
                style = MaterialTheme.typography.labelLarge,
                color = when (finding.severity) {
                    Severity.STOP -> scheme.onErrorContainer
                    Severity.FIX_SOON -> scheme.error
                    Severity.WATCH -> scheme.onSurfaceVariant
                },
            )
            Text(finding.title, style = MaterialTheme.typography.titleMedium)
            Text(finding.evidence, style = MaterialTheme.typography.bodyMedium)
            Text(tr("O que conferir, do mais simples ao mais caro:"), style = MaterialTheme.typography.labelLarge)
            finding.checks.forEachIndexed { i, check -> Text("${i + 1}. $check", style = MaterialTheme.typography.bodyMedium) }
            Text(tr("Teste barato antes de trocar peça"), style = MaterialTheme.typography.labelLarge)
            Text(SimpleTest.of(finding), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun ListCard(title: String, lines: List<String>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            lines.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

/** The same figures in each driving situation, side by side. */
@Composable
private fun RegimeCard(title: String, regimes: List<RegimeStats>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            RegimeRow(listOf("", "min", "rpm", tr("Água"), tr("Volts"), tr("Mist."), tr("Ar")), header = true)
            regimes.forEach { r ->
                fun n(v: Double?, pattern: String) = v?.let { pattern.format(it) } ?: "—"
                RegimeRow(
                    listOf(
                        r.regime.label, "%d:%02d".format(r.seconds / 60, r.seconds % 60), n(r.rpm, "%.0f"), n(r.coolantC?.let { Units.shown(it, "°C") }, "%.0f°"),
                        n(r.volts, "%.1f"), n(r.trimPct, "%+.0f%%"), n(r.intakeAirC?.let { Units.shown(it, "°C") }, "%.0f°"),
                    ),
                    header = false,
                )
            }
        }
    }
}

@Composable
private fun RegimeRow(cells: List<String>, header: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        cells.forEachIndexed { i, cell ->
            Text(
                cell,
                Modifier.weight(if (i == 0) 2.3f else 1f),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
                textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
            )
        }
    }
}

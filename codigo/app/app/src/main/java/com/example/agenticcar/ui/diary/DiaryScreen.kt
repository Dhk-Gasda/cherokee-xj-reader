package com.example.agenticcar.ui.diary

import com.example.agenticcar.text.Texts
import com.example.agenticcar.text.tr
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.agenticcar.data.recording.BoardTripImporter
import com.example.agenticcar.data.db.FuelingEntity
import com.example.agenticcar.data.db.MaintenanceItemEntity
import com.example.agenticcar.data.db.ServiceEntity
import com.example.agenticcar.diary.DiaryState
import com.example.agenticcar.diary.Due
import com.example.agenticcar.diary.DueStatus
import com.example.agenticcar.diary.ItemStatus
import com.example.agenticcar.diary.TripCostRow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private val dateFormat get() = DateTimeFormatter.ofPattern(tr("dd/MM/yyyy"), Texts.locale)
private val tripFormat get() = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Texts.locale)

internal fun dateText(t: Long): String = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(dateFormat)

internal fun kmText(km: Double): String = String.format(Texts.locale, "%,.0f km", km)

internal fun moneyText(value: Double): String = String.format(Texts.locale, "R$ %,.2f", value)

private enum class Section(private val text: String) {
    SERVICES("Manutenção"),
    FUEL("Combustível"),
    TRIPS("Viagens");

    val label: String get() = tr(text)
}

/** What a dialog is editing; null means no dialog. */
private sealed interface Editing {
    data object Odometer : Editing
    data class Service(val item: MaintenanceItemEntity?) : Editing
    data class Item(val item: MaintenanceItemEntity?) : Editing
    data object Fueling : Editing
    data class Delete(val what: String, val action: () -> Unit) : Editing
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiaryRoute(modifier: Modifier = Modifier, viewModel: DiaryViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var section by rememberSaveable { mutableStateOf(Section.SERVICES) }
    var editing by remember { mutableStateOf<Editing?>(null) }
    val close = { editing = null }

    Scaffold(
        modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(tr("Diário")) },
                actions = { TextButton(onClick = { viewModel.shareDiary(context) }) { Text(tr("Enviar")) } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OdometerCard(state) { editing = Editing.Odometer }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Section.entries.forEachIndexed { i, s ->
                    SegmentedButton(
                        selected = section == s,
                        onClick = { section = s },
                        shape = SegmentedButtonDefaults.itemShape(i, Section.entries.size),
                        icon = {},
                    ) { Text(s.label, maxLines = 1) }
                }
            }
            when (section) {
                Section.SERVICES -> ServicesSection(
                    state,
                    onEditItem = { editing = Editing.Item(it) },
                    onLog = { editing = Editing.Service(it) },
                    onDelete = { s -> editing = Editing.Delete("${tr(s.title)}, ${dateText(s.t)}") { viewModel.deleteService(s) } },
                )
                Section.FUEL -> FuelSection(
                    state,
                    onAdd = { editing = Editing.Fueling },
                    onDelete = { f -> editing = Editing.Delete(tr("abastecimento de {0}", dateText(f.t))) { viewModel.deleteFueling(f) } },
                )
                Section.TRIPS -> TripsSection(state) { viewModel.shareTrip(context, it) }
            }
        }
    }

    when (val e = editing) {
        null -> Unit
        Editing.Odometer -> OdometerDialog(state.odometerKm, close) {
            viewModel.setOdometer(it)
            close()
        }
        is Editing.Service -> ServiceDialog(e.item, state.odometerKm, close) {
            viewModel.addService(it)
            close()
        }
        is Editing.Item -> ItemDialog(
            e.item, close,
            onDelete = e.item?.let {
                {
                    viewModel.deleteItem(it)
                    close()
                }
            },
        ) { name, km, months ->
            viewModel.saveItem(e.item, name, km, months)
            close()
        }
        Editing.Fueling -> FuelingDialog(state.odometerKm, state.fuelings.firstOrNull()?.pricePerL, close) {
            viewModel.addFueling(it)
            close()
        }
        is Editing.Delete -> DeleteDialog(e.what, close) {
            e.action()
            close()
        }
    }
}

@Composable
private fun DiaryCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }

@Composable
private fun Muted(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun OdometerCard(state: DiaryState, onEdit: () -> Unit) = DiaryCard {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            val km = state.odometerKm
            val last = state.lastReading
            Text(if (km == null) tr("Hodômetro") else kmText(km), style = MaterialTheme.typography.headlineSmall)
            Muted(
                when {
                    last == null -> tr("Anote a quilometragem do painel para começar")
                    km != null && km - last.km >= 1 -> tr("Estimado. Anotado: {0} em {1}", kmText(last.km), dateText(last.t))
                    else -> tr("Anotado em {0}", dateText(last.t))
                },
            )
        }
        OutlinedButton(onClick = onEdit) { Text(tr("Anotar")) }
    }
}

@Composable
private fun ServicesSection(
    state: DiaryState,
    onEditItem: (MaintenanceItemEntity?) -> Unit,
    onLog: (MaintenanceItemEntity?) -> Unit,
    onDelete: (ServiceEntity) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onLog(null) }) { Text(tr("Anotar conserto")) }
        OutlinedButton(onClick = { onEditItem(null) }) { Text(tr("Novo item")) }
    }
    if (state.items.any { it.due.status == DueStatus.NO_INTERVAL }) {
        Muted(tr("Toque em um item para definir o intervalo. Use o do manual de serviço da 98."))
    }
    DiaryCard {
        state.items.forEach { ItemRow(it, onEdit = { onEditItem(it.item) }, onLog = { onLog(it.item) }) }
    }
    Text(tr("Histórico"), style = MaterialTheme.typography.titleMedium)
    if (state.services.isEmpty()) Muted(tr("Nada anotado ainda."))
    state.services.forEach { s ->
        DiaryCard(Modifier.clickable(onClickLabel = tr("Apagar")) { onDelete(s) }) {
            Text(tr(s.title), style = MaterialTheme.typography.titleSmall)
            Text(
                listOfNotNull(dateText(s.t), kmText(s.km), s.cost?.let(::moneyText)).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
            )
            listOfNotNull(s.part, s.note).forEach { Muted(it) }
        }
    }
}

@Composable
private fun ItemRow(status: ItemStatus, onEdit: () -> Unit, onLog: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClick = onEdit).padding(vertical = 6.dp)) {
            Text(tr(status.item.name), style = MaterialTheme.typography.bodyLarge)
            Text(dueText(status.due), style = MaterialTheme.typography.bodySmall, color = dueColor(status.due.status))
        }
        TextButton(onClick = onLog) { Text(tr("Feito")) }
    }
}

private fun dueText(due: Due): String {
    val km = due.kmLeft?.let { if (it > 0) tr("em {0}", kmText(it)) else tr("passou {0}", kmText(abs(it))) }
    val days = due.daysLeft?.let { if (it > 0) tr("em {0} dias", it) else tr("passou {0} dias", abs(it)) }
    val parts = listOfNotNull(km, days).joinToString(tr(" ou "))
    return when (due.status) {
        DueStatus.OVERDUE -> tr("Vencido: {0}", parts)
        DueStatus.SOON -> tr("Perto: {0}", parts)
        DueStatus.OK -> if (parts.isEmpty()) tr("Anote o hodômetro para calcular") else tr("Próxima {0}", parts)
        DueStatus.NEVER_DONE -> tr("Anote a última troca para calcular")
        DueStatus.NO_INTERVAL -> tr("Intervalo a confirmar no manual")
    }
}

@Composable
private fun dueColor(status: DueStatus): Color = when (status) {
    DueStatus.OVERDUE -> MaterialTheme.colorScheme.error
    DueStatus.SOON -> MaterialTheme.colorScheme.tertiary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun FuelSection(state: DiaryState, onAdd: () -> Unit, onDelete: (FuelingEntity) -> Unit) {
    Button(onClick = onAdd) { Text(tr("Anotar abastecimento")) }
    DiaryCard {
        val latest = state.intervals.firstOrNull()
        if (latest == null) {
            Text(tr("Consumo medido no posto"), style = MaterialTheme.typography.titleMedium)
            Muted(tr("Encha o tanque duas vezes e anote as duas. A conta sai na segunda."))
        } else {
            Text(String.format(Texts.locale, "%.1f km/L", latest.kmPerL), style = MaterialTheme.typography.headlineSmall)
            Muted(tr("Último tanque: {0}, {1}, {2}", kmText(latest.km), String.format(Texts.locale, "%.1f L", latest.litres), moneyText(latest.cost)))
            if (state.intervals.size > 1) {
                val km = state.intervals.sumOf { it.km }
                Muted(String.format(Texts.locale, tr("Média de %d tanques: %.1f km/L"), state.intervals.size, km / state.intervals.sumOf { it.litres }))
            }
        }
        val c = state.calibration
        Muted(
            if (c == null) tr("O custo das viagens ainda usa a estimativa sem correção.")
            else String.format(Texts.locale, tr("Custo das viagens corrigido pelo posto (fator %.2f)."), c.factor),
        )
    }
    state.fuelings.forEach { f ->
        DiaryCard(Modifier.clickable(onClickLabel = tr("Apagar")) { onDelete(f) }) {
            Text("${dateText(f.t)} · ${kmText(f.km)}", style = MaterialTheme.typography.titleSmall)
            Text(
                String.format(Texts.locale, tr("%.2f L a R$ %.3f = %s%s"), f.litres, f.pricePerL, moneyText(f.litres * f.pricePerL), if (f.fullTank) tr(" · tanque cheio") else ""),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun TripsSection(state: DiaryState, onShare: (TripCostRow) -> Unit) {
    Muted(
        when {
            state.trips.isEmpty() -> tr("Nenhuma viagem gravada ainda.")
            state.fuelings.none { it.pricePerL > 0 } -> tr("Anote um abastecimento com o preço para ver o custo das viagens.")
            state.calibration == null -> tr("Custos estimados, ainda sem correção pelo posto.")
            else -> tr("Custos estimados, corrigidos pelo consumo medido no posto.")
        },
    )
    state.trips.forEach { row ->
        val trip = row.trip
        DiaryCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        Instant.ofEpochMilli(trip.id).atZone(ZoneId.systemDefault()).format(tripFormat) + (if (trip.simulated) tr(" (simulada)") else "") + if (BoardTripImporter.dateUnknown(trip)) tr(" (data incerta)") else "",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    val cost = row.cost
                    Text(
                        listOfNotNull(
                            String.format(Texts.locale, "%.1f km", trip.distanceKm),
                            cost?.let { String.format(Texts.locale, "%.2f L", it.litres) },
                            cost?.kmPerL?.let { String.format(Texts.locale, "%.1f km/L", it) },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    cost?.cost?.let { Text(moneyText(it), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
                }
                OutlinedButton(onClick = { onShare(row) }) { Text(tr("Enviar")) }
            }
        }
    }
    if (state.trips.isNotEmpty()) Muted(tr("“Enviar” gera uma planilha da viagem para o Claude analisar. Ela inclui a rota do GPS."))
}

internal fun today(): LocalDate = LocalDate.now()

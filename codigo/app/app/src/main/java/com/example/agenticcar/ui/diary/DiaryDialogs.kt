package com.example.agenticcar.ui.diary

import com.example.agenticcar.text.Texts
import com.example.agenticcar.text.UnitSystem
import com.example.agenticcar.text.Units
import com.example.agenticcar.text.tr
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.agenticcar.data.db.FuelingEntity
import com.example.agenticcar.data.db.MaintenanceItemEntity
import com.example.agenticcar.data.db.ServiceEntity
import com.example.agenticcar.diary.parseDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val milesInUse get() = Units.system == UnitSystem.IMPERIAL

private const val MAX_KM = 2_000_000.0

/** What was typed, in the units in use, as kilometres. */
private fun km(text: String): Double? = parseDecimal(text, grouped = true)?.let { Units.metric(it, "km") }?.takeIf { it in 1.0..MAX_KM }

private fun prefill(km: Double?): String = km?.let { Units.shown(it, "km").roundToLong() }?.toString().orEmpty()

/** A date typed today happened now; an older one is placed at noon, away from midnight and time-zone edges. */
private fun timestamp(epochDay: Long): Long {
    val date = LocalDate.ofEpochDay(epochDay)
    if (date == today()) return System.currentTimeMillis()
    return date.atTime(LocalTime.NOON).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

/**
 * Tests set this to draw the forms in the page: a text field inside a dialog window never becomes
 * idle under Robolectric, so it cannot be typed into there.
 */
internal val LocalFormsInline = staticCompositionLocalOf { false }

@Composable
private fun FormDialog(title: String, valid: Boolean, onDismiss: () -> Unit, onSave: () -> Unit, fields: @Composable () -> Unit) {
    val body = @Composable {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { fields() }
    }
    val save = @Composable { TextButton(onClick = onSave, enabled = valid) { Text(tr("Salvar")) } }
    if (LocalFormsInline.current) {
        Column {
            Text(title)
            save()
            body()
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = body,
        confirmButton = save,
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancelar")) } },
    )
}

@Composable
private fun Field(label: String, value: String, keyboard: KeyboardType = KeyboardType.Text, error: Boolean = false, onChange: (String) -> Unit) = OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(label) },
    singleLine = true,
    isError = error,
    keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    modifier = Modifier.fillMaxWidth(),
)

/** Future dates are refused: they would hide the current odometer reading behind one that has not happened. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateField(epochDay: Long, onChange: (Long) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { picking = true }) { Text(tr("Data: {0}", dateText(timestamp(epochDay)))) }
    if (!picking) return
    // The date picker works in UTC midnights.
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = LocalDate.ofEpochDay(epochDay).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    val picked = picker.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
    DatePickerDialog(
        onDismissRequest = { picking = false },
        confirmButton = {
            TextButton(
                enabled = picked != null && !picked.isAfter(today()),
                onClick = {
                    picked?.let { onChange(it.toEpochDay()) }
                    picking = false
                },
            ) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = { picking = false }) { Text(tr("Cancelar")) } },
    ) { DatePicker(picker) }
}

@Composable
internal fun OdometerDialog(estimate: Double?, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var text by rememberSaveable { mutableStateOf(prefill(estimate)) }
    val value = km(text)
    FormDialog(tr("Quilometragem do painel"), value != null, onDismiss, { value?.let(onSave) }) {
        Field(if (milesInUse) tr("Milhas") else tr("Quilômetros"), text, KeyboardType.Decimal) { text = it }
    }
}

@Composable
internal fun ServiceDialog(item: MaintenanceItemEntity?, odometer: Double?, onDismiss: () -> Unit, onSave: (ServiceEntity) -> Unit) {
    var title by rememberSaveable { mutableStateOf(item?.name?.let { tr(it) }.orEmpty()) }
    var kmText by rememberSaveable { mutableStateOf(prefill(odometer)) }
    var part by rememberSaveable { mutableStateOf("") }
    var cost by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableLongStateOf(today().toEpochDay()) }
    val km = km(kmText)
    val costValue = parseDecimal(cost)
    val costOk = cost.isBlank() || costValue != null
    FormDialog(
        if (item == null) tr("Anotar conserto") else tr(item.name),
        valid = title.isNotBlank() && km != null && costOk,
        onDismiss = onDismiss,
        onSave = {
            if (km != null) {
                onSave(
                    ServiceEntity(
                        itemId = item?.id, t = timestamp(day), km = km, title = item?.name?.takeIf { tr(it) == title.trim() } ?: title.trim(),
                        part = part.trim().ifEmpty { null }, cost = costValue, note = note.trim().ifEmpty { null },
                    ),
                )
            }
        },
    ) {
        if (item == null) Field(tr("O que foi feito"), title) { title = it }
        DateField(day) { day = it }
        Field(tr("Quilometragem ({0})", Units.name("km")), kmText, KeyboardType.Decimal) { kmText = it }
        Field(tr("Peça ou produto"), part) { part = it }
        Field(tr("Custo") + Units.currencyNote, cost, KeyboardType.Decimal, error = !costOk) { cost = it }
        Field(tr("Observação"), note) { note = it }
    }
}

@Composable
internal fun ItemDialog(item: MaintenanceItemEntity?, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (String, Int?, Int?) -> Unit) {
    var name by rememberSaveable { mutableStateOf(item?.name?.let { tr(it) }.orEmpty()) }
    var kmText by rememberSaveable { mutableStateOf(prefill(item?.intervalKm?.toDouble())) }
    var monthsText by rememberSaveable { mutableStateOf(item?.intervalMonths?.toString().orEmpty()) }
    val km = km(kmText)?.roundToInt()
    val months = monthsText.trim().toIntOrNull()?.takeIf { it in 1..240 }
    val kmOk = kmText.isBlank() || km != null
    val monthsOk = monthsText.isBlank() || months != null
    FormDialog(
        if (item == null) tr("Novo item") else tr("Item de manutenção"),
        valid = name.isNotBlank() && kmOk && monthsOk,
        onDismiss = onDismiss,
        // A suggestion left as it was keeps following the language.
        onSave = { onSave(item?.name?.takeIf { tr(it) == name.trim() } ?: name.trim(), km, months) },
    ) {
        Field(tr("Nome"), name) { name = it }
        Field(tr("Trocar a cada ({0})", Units.name("km")), kmText, KeyboardType.Decimal, error = !kmOk) { kmText = it }
        Field(tr("Ou a cada (meses)"), monthsText, KeyboardType.Number, error = !monthsOk) { monthsText = it }
        Text(
            tr("Vale o que vencer primeiro. Deixe em branco o que ainda não souber."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (onDelete != null) TextButton(onClick = onDelete) { Text(tr("Apagar item"), color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
internal fun FuelingDialog(odometer: Double?, lastPrice: Double?, onDismiss: () -> Unit, onSave: (FuelingEntity) -> Unit) {
    var kmText by rememberSaveable { mutableStateOf(prefill(odometer)) }
    var litresText by rememberSaveable { mutableStateOf("") }
    var priceText by rememberSaveable { mutableStateOf(lastPrice?.let { String.format(Texts.locale, if (milesInUse) "%.3f" else "%.2f", Units.shown(it, "/L")) }.orEmpty()) }
    var full by rememberSaveable { mutableStateOf(true) }
    var day by rememberSaveable { mutableLongStateOf(today().toEpochDay()) }
    val km = km(kmText)
    val litres = parseDecimal(litresText)?.let { Units.metric(it, "L") }?.takeIf { it in 0.1..500.0 }
    val price = parseDecimal(priceText)?.let { Units.metric(it, "/L") }?.takeIf { it > 0 }
    FormDialog(
        tr("Anotar abastecimento"),
        valid = km != null && litres != null && price != null,
        onDismiss = onDismiss,
        onSave = {
            if (km != null && litres != null && price != null) {
                onSave(FuelingEntity(t = timestamp(day), km = km, litres = litres, pricePerL = price, fullTank = full))
            }
        },
    ) {
        DateField(day) { day = it }
        Field(tr("Quilometragem ({0})", Units.name("km")), kmText, KeyboardType.Decimal) { kmText = it }
        Field(if (milesInUse) tr("Galões") else tr("Litros"), litresText, KeyboardType.Decimal) { litresText = it }
        Field((if (milesInUse) tr("Preço por galão") else tr("Preço por litro")) + Units.currencyNote, priceText, KeyboardType.Decimal) { priceText = it }
        Row(Modifier.fillMaxWidth().clickable { full = !full }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = full, onCheckedChange = { full = it })
            Text(tr("Enchi o tanque"))
        }
    }
}

@Composable
internal fun DeleteDialog(what: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(tr("Apagar?")) },
    text = { Text(tr("Apagar do diário: {0}. Não dá para desfazer.", what)) },
    confirmButton = { TextButton(onClick = onConfirm) { Text(tr("Apagar"), color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancelar")) } },
)

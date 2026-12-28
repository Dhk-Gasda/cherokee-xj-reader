package com.example.agenticcar.ui.vehicle

import com.example.agenticcar.text.Units
import com.example.agenticcar.text.tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.agenticcar.R
import com.example.agenticcar.alerts.AlertSettings
import com.example.agenticcar.data.EngineControl
import com.example.agenticcar.data.EngineSetup
import com.example.agenticcar.data.EngineState
import com.example.agenticcar.data.VehicleProfile
import com.example.agenticcar.data.VehicleSettings
import com.example.agenticcar.diary.decimalText
import com.example.agenticcar.diary.parseDecimal
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class ProfileViewModel @Inject constructor(private val vehicle: VehicleSettings, private val alerts: AlertSettings) : ViewModel() {
    val profile = vehicle.profile

    fun save(value: VehicleProfile) {
        vehicle.save(value)
        alerts.profileChanged()
    }
}

/** Which car this is and what was changed in it. */
@Composable
fun ProfileCard(modifier: Modifier = Modifier, viewModel: ProfileViewModel = hiltViewModel()) {
    val saved by viewModel.profile.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(false) }
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.vehicle_title), style = MaterialTheme.typography.titleMedium)
            if (editing) {
                ProfileForm(saved, onCancel = { editing = false }) {
                    viewModel.save(it)
                    editing = false
                }
            } else {
                Text(
                    saved.title + (saved.displacementL?.let { tr(", motor {0}", show(it)) } ?: "") + ", " + saved.engine.label,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (saved.notes.isNotBlank()) Text(saved.notes, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { editing = true }) { Text(tr("Mudar carro ou motor")) }
            }
        }
    }
}

private fun show(v: Double) = decimalText(v)

@Composable
fun ProfileForm(saved: VehicleProfile, onCancel: () -> Unit, onSave: (VehicleProfile) -> Unit) {
    var name by rememberSaveable { mutableStateOf(saved.name) }
    var year by rememberSaveable { mutableStateOf(saved.year?.toString().orEmpty()) }
    var litres by rememberSaveable { mutableStateOf(saved.displacementL?.let(::show).orEmpty()) }
    var setup by rememberSaveable { mutableStateOf(saved.engine.setup) }
    var control by rememberSaveable { mutableStateOf(saved.engine.control) }
    var boostSensor by rememberSaveable { mutableStateOf(saved.engine.boostSensor) }
    var notes by rememberSaveable { mutableStateOf(saved.notes) }

    val typedYear = year.trim().toIntOrNull()
    val typedLitres = parseDecimal(litres)
    val edited = VehicleProfile(
        name.trim(), typedYear, typedLitres,
        EngineState(setup, control, boostSensor && setup == EngineSetup.TURBO), notes.trim(),
    ).takeIf { it.valid && (year.isBlank() || typedYear != null) && (litres.isBlank() || typedLitres != null) }

    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(tr("Nome do carro")) }, singleLine = true)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            year, { year = it }, Modifier.weight(1f), label = { Text(tr("Ano")) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        OutlinedTextField(
            litres, { litres = it }, Modifier.weight(1f), label = { Text(tr("Motor (litros)")) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
    }
    if (typedYear != VehicleProfile.REFERENCE_YEAR) Hint(tr("Os limites do check-up são da 4.0 de 1998. Em outro ano ou motor, confira no manual."))

    Text(tr("Motor"), style = MaterialTheme.typography.titleSmall)
    Choices(EngineSetup.entries, setup, { it.label }) { setup = it }
    if (setup == EngineSetup.TURBO) {
        Row(
            Modifier.fillMaxWidth().toggleable(boostSensor, role = Role.Checkbox) { boostSensor = it }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Checkbox(boostSensor, onCheckedChange = null)
            Text(tr("O módulo original já lê pressão de turbo (sensor MAP trocado e módulo recalibrado)"), style = MaterialTheme.typography.bodyMedium)
        }
        Hint(tr("Sem isso, o app não enxerga a pressão do turbo. Com turbo, o alarme de água toca mais cedo: {0} e {1}, se você não tiver mudado os níveis.", Units.number(108.0, "°C"), Units.text(112.0, "°C")))
    }

    Text(tr("Quem comanda o motor"), style = MaterialTheme.typography.titleSmall)
    Choices(EngineControl.entries, control, { it.label }) { control = it }
    when (control) {
        EngineControl.FACTORY -> Unit
        EngineControl.ASSISTED -> Hint(tr("O leitor continua falando só com o módulo original. O check-up deixa de julgar mistura e sonda."))
        EngineControl.REPLACED -> Text(
            stringResource(R.string.alerts_no_factory_module),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
    }

    OutlinedTextField(
        notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text(tr("O que foi mudado (opcional)")) },
        placeholder = { Text(tr("Turbo, bicos, pneus")) }, minLines = 2,
    )
    Hint(tr("Vale a partir da próxima viagem. As viagens já gravadas ficam como estavam."))
    if (edited == null) Text(tr("Confira o ano e o tamanho do motor."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { edited?.let(onSave) }, enabled = edited != null) { Text(stringResource(R.string.action_save)) }
        TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
    }
}

@Composable
private fun <T> Choices(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(Modifier.selectableGroup()) {
        options.forEach { option ->
            Row(
                Modifier.fillMaxWidth().selectable(option == selected, role = Role.RadioButton) { onSelect(option) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RadioButton(option == selected, onClick = null)
                Text(label(option), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

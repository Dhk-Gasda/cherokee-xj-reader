package com.example.agenticcar.ui.alerts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.agenticcar.R
import com.example.agenticcar.alerts.ActiveAlert
import com.example.agenticcar.alerts.AlarmSounder
import com.example.agenticcar.alerts.AlertLevel
import com.example.agenticcar.alerts.AlertMonitor
import com.example.agenticcar.alerts.AlertSettings
import com.example.agenticcar.alerts.AlertState
import com.example.agenticcar.alerts.AlertThresholds
import com.example.agenticcar.alerts.WatchStatus
import com.example.agenticcar.data.EngineControl
import com.example.agenticcar.data.VehicleProfile
import com.example.agenticcar.data.VehicleSettings
import com.example.agenticcar.diary.decimalText
import com.example.agenticcar.diary.parseDecimal
import com.example.agenticcar.text.Units
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToLong

@HiltViewModel
class AlertsViewModel @Inject constructor(
    private val monitor: AlertMonitor,
    private val settings: AlertSettings,
    private val sounder: AlarmSounder,
    private val car: VehicleSettings,
) : ViewModel() {
    val state: StateFlow<AlertState> = monitor.state
    val thresholds: StateFlow<AlertThresholds> = settings.thresholds
    private var testing: Job? = null

    fun silence() = monitor.silence()

    val vehicle: StateFlow<VehicleProfile> = car.profile
    val defaults: AlertThresholds get() = settings.defaults

    fun save(value: AlertThresholds) = settings.save(value)

    fun reset() = settings.reset()

    fun volumeLow(): Boolean = sounder.volumeLow

    /** Both sounds, so they can be told apart later. */
    fun test() {
        if (testing?.isActive == true) return
        testing = viewModelScope.launch {
            monitor.test(AlertLevel.ATTENTION)
            delay(700)
            monitor.test(AlertLevel.CRITICAL)
        }
    }
}

private val CriticalRed = Color(0xFFB3141D)
private val AttentionAmber = Color(0xFFFFB300)

/** Across the top of every tab: the most severe alert, if any, and always whether the car is being watched. */
@Composable
fun AlertHeader(modifier: Modifier = Modifier, viewModel: AlertsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(modifier) {
        val alert = state.active.firstOrNull()
        if (alert != null) AlertBanner(alert, state.silenced, viewModel::silence)
        // The banner, when there is one, already sits under the status bar.
        WatchStrip(state.watch, if (alert != null) Modifier.consumeWindowInsets(TopInset) else Modifier)
    }
}

private val TopInset @Composable get() = WindowInsets.statusBars.only(WindowInsetsSides.Top)

@Composable
private fun WatchStrip(watch: WatchStatus, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val age = watch.ageMs?.let { ageText(it) }
    val text = when {
        watch.watching && age != null -> stringResource(R.string.watch_on, age)
        age != null -> stringResource(R.string.watch_off_since, age)
        watch.connected -> stringResource(R.string.watch_off_no_reading)
        else -> stringResource(R.string.watch_off_disconnected)
    }
    val (background, content) = when {
        watch.watching -> scheme.primaryContainer to scheme.onPrimaryContainer
        // It was watching and no longer is.
        age != null -> scheme.errorContainer to scheme.onErrorContainer
        else -> scheme.surfaceVariant to scheme.onSurfaceVariant
    }
    Text(
        text,
        modifier
            .fillMaxWidth()
            .background(background)
            .windowInsetsPadding(TopInset)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        color = content,
    )
}

@Composable
private fun ageText(ms: Long): String = when {
    ms < 1_000 -> stringResource(R.string.age_now)
    ms < 60_000 -> stringResource(R.string.age_seconds, ms / 1_000)
    else -> stringResource(R.string.age_minutes, ms / 60_000)
}

/** Readable at a glance. */
@Composable
private fun AlertBanner(alert: ActiveAlert, silenced: Boolean, onSilence: () -> Unit, modifier: Modifier = Modifier) {
    val message = alert.message(LocalContext.current.resources)
    val critical = alert.level == AlertLevel.CRITICAL
    val background = if (critical) CriticalRed else AttentionAmber
    val content = if (critical) Color.White else Color.Black
    Column(
        modifier
            .fillMaxWidth()
            .background(background)
            .windowInsetsPadding(TopInset)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive },
    ) {
        Text(message.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = content)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(message.action, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = content)
            if (silenced) {
                Text(stringResource(R.string.alert_silenced), style = MaterialTheme.typography.labelMedium, color = content)
            } else {
                Button(
                    onClick = onSilence,
                    colors = ButtonDefaults.buttonColors(containerColor = content, contentColor = background),
                ) { Text(stringResource(R.string.alert_silence)) }
            }
        }
    }
}

@Composable
fun AlertsCard(modifier: Modifier = Modifier, viewModel: AlertsViewModel = hiltViewModel()) {
    val saved by viewModel.thresholds.collectAsStateWithLifecycle()
    val vehicle by viewModel.vehicle.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    var volumeLow by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        volumeLow = viewModel.volumeLow()
        onPauseOrDispose { }
    }
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.alerts_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.alerts_active_none), style = MaterialTheme.typography.bodyMedium)
            if (vehicle.engine.control == EngineControl.REPLACED) {
                Text(stringResource(R.string.alerts_no_factory_module), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            if (volumeLow) {
                Text(stringResource(R.string.alerts_volume_low), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = viewModel::test) { Text(stringResource(R.string.alerts_test)) }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(stringResource(if (expanded) R.string.action_hide else R.string.alerts_levels))
                }
            }
            // Figures half typed in one system must not come back as if they were in the other.
            if (expanded) key(Units.system) { LevelFields(saved, viewModel.defaults, viewModel::save, viewModel::reset) }
        }
    }
}

@Composable
private fun LevelFields(saved: AlertThresholds, defaults: AlertThresholds, onSave: (AlertThresholds) -> Unit, onReset: () -> Unit) {
    fun show(v: Double) = decimalText((v * 10).roundToLong() / 10.0).removeSuffix(".0").removeSuffix(",0")
    fun degrees(celsius: Double) = show(Units.shown(celsius, "°C"))
    // A level left as it was is kept to the last decimal, not converted back and forth.
    fun celsius(text: String, before: Double) = if (text == degrees(before)) before else parseDecimal(text)?.let { Units.metric(it, "°C") }
    var attention by rememberSaveable(saved) { mutableStateOf(degrees(saved.coolantAttentionC)) }
    var critical by rememberSaveable(saved) { mutableStateOf(degrees(saved.coolantCriticalC)) }
    var low by rememberSaveable(saved) { mutableStateOf(show(saved.chargingLowV)) }
    var high by rememberSaveable(saved) { mutableStateOf(show(saved.chargingHighV)) }
    var battery by rememberSaveable(saved) { mutableStateOf(show(saved.batteryLowV)) }
    val values = listOf(celsius(attention, saved.coolantAttentionC), celsius(critical, saved.coolantCriticalC)) + listOf(low, high, battery).map { parseDecimal(it) }
    val edited = if (values.any { it == null }) {
        null
    } else {
        AlertThresholds(values[0]!!, values[1]!!, values[2]!!, values[3]!!, values[4]!!).takeIf { it.valid }
    }

    Text(
        stringResource(R.string.alerts_help),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    LevelField(R.string.alerts_coolant_attention, attention) { attention = it }
    LevelField(R.string.alerts_coolant_critical, critical) { critical = it }
    LevelField(R.string.alerts_charging_low, low) { low = it }
    LevelField(R.string.alerts_charging_high, high) { high = it }
    LevelField(R.string.alerts_battery_low, battery) { battery = it }
    if (edited == null) {
        Text(stringResource(R.string.alerts_invalid), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { edited?.let(onSave) }, enabled = edited != null && edited != saved) { Text(stringResource(R.string.action_save)) }
        TextButton(onClick = onReset, enabled = saved != defaults) { Text(stringResource(R.string.alerts_reset)) }
    }
}

@Composable
private fun LevelField(label: Int, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label, Units.name("°C"))) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}

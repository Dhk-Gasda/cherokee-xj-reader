package com.example.agenticcar.alerts

import com.example.agenticcar.data.recording.Reading
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

data class AlertState(
    /** Most severe first. */
    val active: List<ActiveAlert> = emptyList(),
    /** True when something is active but the user has silenced it. */
    val silenced: Boolean = false,
    val watch: WatchStatus = WatchStatus(),
)

/**
 * Feeds the [AlertEngine] and makes the noise. The foreground service calls [run] for as long as a
 * session lasts, so alarms work with the screen off or another app in front.
 */
@Singleton
class AlertMonitor @Inject constructor(
    private val settings: AlertSettings,
    private val sounder: AlarmSounder,
) {
    private val engine = AlertEngine(settings.thresholds.value)

    private val _state = MutableStateFlow(AlertState())
    val state: StateFlow<AlertState> = _state.asStateFlow()

    /** What should be sounding now. A new or worse alert wakes the sound loop at once. */
    private val audible = MutableStateFlow<Pair<AlertKind, AlertLevel>?>(null)

    fun onReadings(t: Long, readings: List<Reading>) = change(t) { onReadings(t, readings) }

    fun onConnected(t: Long) = change(t) { onConnected(t) }

    fun onLinkLost(t: Long, carSilent: Boolean) = change(t) { onLinkLost(t, carSilent) }

    fun reset() = change(System.currentTimeMillis()) { reset() }

    fun silence() {
        val now = System.currentTimeMillis()
        change(now) { silence(now) }
    }

    /** Plays a sample, so the volume can be checked before driving. */
    suspend fun test(level: AlertLevel) = sounder.play(level)

    suspend fun run(): Unit = coroutineScope {
        launch {
            // Time-based rules, such as missing readings, must fire even when nothing arrives.
            while (true) {
                val now = System.currentTimeMillis()
                change(now) { tick(now) }
                delay(TICK_MS)
            }
        }
        while (true) {
            val current = audible.filterNotNull().first()
            sounder.play(current.second)
            val pause = if (current.second == AlertLevel.CRITICAL) CRITICAL_PAUSE_MS else ATTENTION_PAUSE_MS
            withTimeoutOrNull(pause) { audible.first { it != current } }
        }
    }

    @Synchronized
    private fun change(t: Long, block: AlertEngine.() -> Unit) {
        engine.thresholds = settings.thresholds.value
        engine.block()
        val loudest = engine.audible(t)
        audible.value = loudest?.let { it.kind to it.level }
        _state.value = AlertState(
            active = engine.active,
            silenced = engine.active.isNotEmpty() && loudest == null,
            watch = engine.watch(t),
        )
    }

    private companion object {
        const val TICK_MS = 1_000L
        const val CRITICAL_PAUSE_MS = 1_500L
        const val ATTENTION_PAUSE_MS = 30_000L
    }
}

package com.example.agenticcar.alerts

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** No computador quem apita é a página aberta: aqui só se conta cada toque, e ela toca os que ainda não tocou. */
class AlarmSounder {
    data class Toque(val numero: Long = 0, val critico: Boolean = false)

    private val _toque = MutableStateFlow(Toque())
    val toque = _toque.asStateFlow()

    suspend fun play(level: AlertLevel) {
        _toque.value = Toque(_toque.value.numero + 1, level == AlertLevel.CRITICAL)
        delay(BURST_MS)
    }

    private companion object {
        const val BURST_MS = 2_000L
    }
}

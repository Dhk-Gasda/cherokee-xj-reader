package com.example.agenticcar.service.board

import android.content.Context
import android.util.Log
import com.example.agenticcar.protocol.board.BoardHello
import com.example.agenticcar.protocol.board.BoardProgram
import com.example.agenticcar.text.tr
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** The last board that the app talked to. */
data class KnownBoard(val address: String, val firmware: String, val updatable: Boolean)

sealed interface BoardUpdateState {
    data object Idle : BoardUpdateState
    data class Sending(val percent: Int) : BoardUpdateState
    /** The board has the whole program and restarts with it. */
    data object Checking : BoardUpdateState
    data class Done(val version: String) : BoardUpdateState
    /** It answers, but with [version]: the new program did not work and the board put the old one back. */
    data class WentBack(val version: String) : BoardUpdateState
    data class Failed(val message: String) : BoardUpdateState
}

/**
 * Sends the board program that comes inside this app. The board keeps the old one until the new one has
 * arrived whole, was checked and answered somebody, so no failure here leaves it without a program.
 */
@Singleton
class BoardUpdater(private val load: () -> ByteArray) {

    @Inject constructor(@ApplicationContext context: Context) : this({ context.assets.open(ASSET).use { it.readBytes() } })

    /** The program inside the app; null when the file is missing or spoiled. */
    val program: BoardProgram? by lazy {
        try {
            BoardProgram.parse(load())
        } catch (e: IOException) {
            Log.e("BoardUpdater", "No board program in the app", e)
            null
        }
    }

    private val _state = MutableStateFlow<BoardUpdateState>(BoardUpdateState.Idle)
    val state: StateFlow<BoardUpdateState> = _state.asStateFlow()

    /** Kept while the link comes and goes, as it does with the engine off, which is when to update. */
    private val _board = MutableStateFlow<KnownBoard?>(null)
    val board: StateFlow<KnownBoard?> = _board.asStateFlow()

    fun onHello(address: String, hello: BoardHello) {
        _board.value = KnownBoard(address, hello.firmware, hello.can(BoardHello.UPDATE))
    }

    /** The user let go of the board. */
    fun forget() {
        _board.value = null
        _state.value = BoardUpdateState.Idle
    }

    /** One whole update. Never throws for a failure of the board or of the link: it ends in [state]. */
    suspend fun run(address: String, open: suspend () -> BoardLink) {
        val program = program ?: return
        _state.value = BoardUpdateState.Sending(0)
        try {
            val link = open()
            try {
                link.connect(address)
                link.update(program) { _state.value = BoardUpdateState.Sending(it) }
            } finally {
                link.close()
            }
            _state.value = BoardUpdateState.Checking
            val version = versionAfterRestart(address, open)
            _state.value = when (version) {
                null -> BoardUpdateState.Failed(tr("O programa foi enviado, mas a placa ainda não respondeu. Se ela não voltar em 5 minutos, desligue e ligue a chave LIGA dela."))
                program.version -> BoardUpdateState.Done(version)
                else -> BoardUpdateState.WentBack(version)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("BoardUpdater", "Update stopped", e)
            _state.value = BoardUpdateState.Failed(e.message ?: e::class.simpleName.orEmpty())
        } finally {
            // Cancelled half-way: the board throws away what it got.
            if (_state.value.running) _state.value = BoardUpdateState.Idle
        }
    }

    /** Talking to the board is also what makes it keep the new program. */
    private suspend fun versionAfterRestart(address: String, open: suspend () -> BoardLink): String? = withTimeoutOrNull(RESTART_LIMIT_MS) {
        var version: String? = null
        while (version == null) {
            delay(RESTART_PAUSE_MS)
            val link = open()
            try {
                link.connect(address)
                version = link.board?.firmware
            } catch (e: IOException) {
                Log.i("BoardUpdater", "Not back yet: ${e.message}")
            } finally {
                link.close()
            }
        }
        version
    }

    private companion object {
        const val ASSET = "placa/leitor-xj.bin"
        const val RESTART_PAUSE_MS = 4_000L
        const val RESTART_LIMIT_MS = 90_000L
    }
}

val BoardUpdateState.running: Boolean get() = this is BoardUpdateState.Sending || this is BoardUpdateState.Checking

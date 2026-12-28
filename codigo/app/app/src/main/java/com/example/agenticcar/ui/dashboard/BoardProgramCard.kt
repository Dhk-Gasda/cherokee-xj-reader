package com.example.agenticcar.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.agenticcar.service.ServiceLauncher
import com.example.agenticcar.service.board.BoardUpdateState
import com.example.agenticcar.service.board.BoardUpdater
import com.example.agenticcar.service.board.KnownBoard
import com.example.agenticcar.text.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class BoardProgramViewModel @Inject constructor(
    updater: BoardUpdater,
    private val service: ServiceLauncher,
) : ViewModel() {
    val board = updater.board
    val state = updater.state
    val program = updater.program

    fun update(board: KnownBoard) = service.updateBoard(board.address)
}

/** Only for our own board. Shows its program and replaces it by Bluetooth. */
@Composable
fun BoardProgramCard(viewModel: BoardProgramViewModel = hiltViewModel()) {
    val board by viewModel.board.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val known = board ?: return
    val program = viewModel.program ?: return
    BoardProgramContent(known, program.version, program.isNewerThan(known.firmware), state, onUpdate = { viewModel.update(known) })
}

@Composable
internal fun BoardProgramContent(board: KnownBoard, version: String, newer: Boolean, state: BoardUpdateState, onUpdate: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Programa da placa"), style = MaterialTheme.typography.titleMedium)
            when (state) {
                is BoardUpdateState.Sending -> {
                    LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    Text(tr("Enviando o programa: {0}%. Não ligue o motor e fique perto da placa.", state.percent))
                    return@Column
                }
                BoardUpdateState.Checking -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(tr("Programa enviado. A placa está reiniciando com ele."))
                    return@Column
                }
                is BoardUpdateState.Done -> Text(tr("Placa atualizada para o programa {0}.", state.version))
                is BoardUpdateState.WentBack -> Problem(tr("O programa novo não funcionou, e a placa voltou sozinha ao {0}.", state.version))
                is BoardUpdateState.Failed -> Problem(state.message)
                BoardUpdateState.Idle -> if (!newer) Muted(tr("Versão {0}, em dia.", board.firmware))
            }
            if (!newer) return@Column
            Text(tr("A placa tem o programa {0}, e este app traz o {1}.", board.firmware, version))
            if (!board.updatable) {
                Muted(tr("Esta placa ainda não aceita a troca por Bluetooth. Atualize uma vez pela USB-C, com o computador."))
                return@Column
            }
            Text(tr("1. Desligue o motor.\n2. Toque no botão BOOT da placa.\n3. Em até 2 minutos, toque em Atualizar e deixe o celular perto dela."))
            Muted(tr("Leva alguns minutos, e a leitura do carro para enquanto isso. Se algo falhar, a placa continua com o programa que tem."))
            Button(onClick = onUpdate) { Text(tr("Atualizar a placa")) }
        }
    }
}

@Composable
private fun Problem(text: String) = Text(text, color = MaterialTheme.colorScheme.error)

@Composable
private fun Muted(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

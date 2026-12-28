package computador

import android.util.Log
import com.example.agenticcar.alerts.AlertMonitor
import com.example.agenticcar.data.ObdConnectionState
import com.example.agenticcar.data.TelemetryState
import com.example.agenticcar.data.recording.BoardTripImporter
import com.example.agenticcar.data.recording.TelemetryRecorder
import com.example.agenticcar.service.BoardTakenException
import com.example.agenticcar.service.BusSource
import com.example.agenticcar.service.CarSilentException
import com.example.agenticcar.service.ObdSession
import com.example.agenticcar.service.SimScenario
import com.example.agenticcar.service.board.BoardLink
import com.example.agenticcar.service.board.BoardTransport
import com.example.agenticcar.service.board.RawBusLog
import com.example.agenticcar.service.board.SimulatedBoardTransport
import com.example.agenticcar.service.board.SimulatedTrips
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Acha a placa, conversa com ela e tenta de novo quando a ligação cai. Faz no computador o que o serviço em segundo plano faz no celular. */
class Conexao(
    private val estado: TelemetryState,
    private val gravador: TelemetryRecorder,
    private val alarmes: AlertMonitor,
    private val viagens: BoardTripImporter,
    private val bruto: RawBusLog,
    private val escopo: CoroutineScope,
    private val portas: () -> List<Porta> = PlacaUsb::portas,
    private val placaUsb: () -> BoardTransport = ::PlacaUsb,
) {
    sealed interface Fase {
        data object Parada : Fase
        data object Procurando : Fase
        data class EmUso(val onde: String, val simulada: Boolean) : Fase

        /** O celular mandou o próprio aviso de chegada e ficou com a placa. Só volta se a pessoa pedir. */
        data object CelularAssumiu : Fase
    }

    @Volatile var fase: Fase = Fase.Parada
        private set

    /** Quantas viagens vieram da memória da placa desde que o programa abriu. */
    @Volatile var viagensTrazidas = 0
        private set

    @Volatile var trazendo = false
        private set

    private var trabalho: Job? = null
    @Volatile private var aberta: BoardLink? = null

    /** [onde]: null procura a placa sozinho; senão, o nome de uma porta ou de uma simulação. */
    @Synchronized
    fun conecta(onde: String?) {
        desconecta()
        fase = Fase.Procurando
        trabalho = escopo.launch {
            launch { alarmes.run() }
            launch {
                while (isActive) {
                    delay(1_000)
                    gravador.dropStale(System.currentTimeMillis())
                }
            }
            insiste(onde)
        }
    }

    @Synchronized
    fun desconecta() {
        trabalho?.cancel()
        trabalho = null
        aberta?.close()
        alarmes.reset()
        gravador.onDisconnected(System.currentTimeMillis())
        estado.setObd(ObdConnectionState.Disconnected)
        fase = Fase.Parada
    }

    private suspend fun insiste(onde: String?) {
        val simulacao = onde?.let(SimScenario::byAddress)
        var seguidas = 0
        while (true) {
            val porta = onde ?: espera()
            seguidas = if (umaVez(porta, simulacao)) seguidas + 1 else 0
            if (fase == Fase.CelularAssumiu) return
            // Carro desligado: tentativas cada vez mais espaçadas, como no app. Tirar o cabo encerra a espera.
            var falta = (ESPERA_MS shl (seguidas - 3).coerceIn(0, 4)).coerceAtMost(60_000L)
            while (falta > 0) {
                delay(1_000)
                falta -= 1_000
                if (onde == null && portas().none { it.nome == porta }) break
            }
        }
    }

    private suspend fun espera(): String {
        while (true) {
            portas().firstOrNull { it.placa }?.let { return it.nome }
            if (fase != Fase.Procurando) {
                fase = Fase.Procurando
                estado.setObd(ObdConnectionState.Disconnected)
            }
            delay(1_500)
        }
    }

    /** Uma ligação, do começo ao fim. Devolve se ela acabou por o carro estar parado. */
    private suspend fun umaVez(porta: String, simulacao: SimScenario?): Boolean {
        fase = Fase.EmUso(simulacao?.label ?: porta, simulacao != null)
        val registro = bruto.open(simulated = simulacao != null)
        val placa = if (simulacao != null) SimulatedBoardTransport(simulacao, trips = SimulatedTrips.sample()) else placaUsb()
        val ligacao = BoardLink(placa, estado::setBoardMode, registro)
        aberta = ligacao
        var trazer: Job? = null
        var sessao: ObdSession? = null
        var pronta = false
        try {
            estado.setObd(ObdConnectionState.Connecting(porta))
            val nome = ligacao.connect(porta)
            estado.setObd(ObdConnectionState.Initializing(nome))
            trazer = escopo.launch {
                trazendo = true
                try {
                    viagensTrazidas += viagens.bring(ligacao, simulated = simulacao != null)
                } finally {
                    trazendo = false
                }
            }
            sessao = ObdSession(ligacao, gravador, nome, simulated = simulacao != null)
            sessao.run(onReady = {
                pronta = true
                estado.setObd(ObdConnectionState.Connected(nome))
            })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Desconectar de propósito também chega aqui como erro de leitura.
            currentCoroutineContext().ensureActive()
            Log.i("Conexao", "ligação com $porta acabou: ${e.message}")
            val calado = e is CarSilentException || sessao?.carWentQuiet == true
            alarmes.onLinkLost(System.currentTimeMillis(), calado)
            val parado = (calado || !pronta) && alarmes.state.value.active.isEmpty()
            estado.setObd(ObdConnectionState.Error(if (e is BoardTakenException) fala(CELULAR_ASSUMIU) else e.message ?: e::class.simpleName.orEmpty()))
            if (e is BoardTakenException) fase = Fase.CelularAssumiu
            // Com o carro parado não há o que vigiar: a ligação fica de pé até as viagens da placa chegarem.
            else if (parado) terminaDeTrazer(ligacao, trazer)
            return parado
        } finally {
            trazer?.cancel()
            ligacao.close()
            registro.close()
            aberta = null
            estado.setBoardMode(null)
            gravador.onDisconnected(System.currentTimeMillis())
        }
    }

    private suspend fun terminaDeTrazer(ligacao: BoardLink, trazer: Job?) {
        withTimeoutOrNull(LIMITE_VIAGENS_MS) {
            while (trazer?.isActive == true && ligacao.isConnected && !(ligacao as BusSource).busAlive) delay(500)
        }
    }

    companion object {
        const val CELULAR_ASSUMIU = "O celular assumiu a placa, e este programa parou de vigiar o carro. Para voltar, clique em Conectar."
        private const val ESPERA_MS = 5_000L

        /** Pela USB, a memória inteira da placa pode levar vários minutos. */
        private const val LIMITE_VIAGENS_MS = 1_800_000L
    }
}

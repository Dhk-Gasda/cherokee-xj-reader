package computador

import android.content.Context
import android.util.Log
import com.example.agenticcar.alerts.AlarmSounder
import com.example.agenticcar.alerts.AlertMonitor
import com.example.agenticcar.alerts.AlertSettings
import com.example.agenticcar.checkup.CheckupService
import com.example.agenticcar.checkup.ReferenceStore
import com.example.agenticcar.data.TelemetryState
import com.example.agenticcar.data.VehicleSettings
import com.example.agenticcar.data.db.TelemetryDatabase
import com.example.agenticcar.data.recording.BoardTripImporter
import com.example.agenticcar.data.recording.TelemetryRecorder
import com.example.agenticcar.data.recording.TelemetryWriter
import com.example.agenticcar.diary.DiaryRepository
import com.example.agenticcar.protocol.mcp.ObdMcpTools
import com.example.agenticcar.protocol.mcp.TelemetryQueries
import com.example.agenticcar.service.board.BoardTransport
import com.example.agenticcar.service.board.RawBusLog
import com.example.agenticcar.text.Language
import com.example.agenticcar.text.UnitSystem
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.io.File

/** Todas as peças, ligadas uma vez. No celular quem faz isto é o Hilt. */
class Programa(val pasta: File) {
    val escopo = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.e("Programa", "Erro em segundo plano", e) },
    )
    private val contexto = Context(pasta.apply { mkdirs() }).also { Idioma.inicia(it); Unidades.inicia(it) }

    /** O nome dado ao arquivo de viagens antigo, se ele estava estragado nesta abertura. */
    val viagensSeparadas: String? = TelemetryDatabase.separaEstragado(contexto)
    private val banco = TelemetryDatabase.build(contexto)
    val dao = banco.telemetryDao()
    val estado = TelemetryState()
    val carro = VehicleSettings(contexto)
    private val niveis = AlertSettings(contexto, carro)
    val apito = AlarmSounder()
    val alarmes = AlertMonitor(niveis, apito)
    private val escritor = TelemetryWriter(banco, escopo)
    internal val gravador = TelemetryRecorder(escritor, estado, carro, alarmes, niveis)
    val consultas = TelemetryQueries(dao)
    val checkup = CheckupService(dao, consultas, niveis, ReferenceStore(contexto), carro)
    val bruto = RawBusLog(contexto)
    val conexao = novaConexao()
    val ferramentas = Ferramentas(
        ObdMcpTools(dao, consultas, estado, DiaryRepository(banco.diaryDao(), contexto), checkup, carro, contexto).createServer(), this,
    )

    /** Os testes trocam a USB por outra coisa. */
    internal fun novaConexao(portas: () -> List<Porta> = PlacaUsb::portas, placaUsb: () -> BoardTransport = ::PlacaUsb) =
        Conexao(estado, gravador, alarmes, BoardTripImporter(escritor, banco, carro, niveis, contexto), bruto, escopo, portas, placaUsb)

    fun falaEm(idioma: Language) = Idioma.escolhe(contexto, idioma)

    fun medeEm(sistema: UnitSystem) = Unidades.escolhe(contexto, sistema)

    /** Fecha a viagem em andamento e espera ela chegar ao disco. */
    fun encerra() {
        conexao.desconecta()
        runBlocking { delay(1_800) }
        runCatching { banco.close() }
    }

    companion object {
        val versao: String by lazy { Programa::class.java.getResource("/versao.txt")!!.readText().trim() }
    }
}

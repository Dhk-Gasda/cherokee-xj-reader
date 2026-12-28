package computador

import android.content.Context
import com.example.agenticcar.text.Language
import com.example.agenticcar.text.Texts
import com.example.agenticcar.text.UnitSystem
import com.example.agenticcar.text.Units
import java.util.Locale

/** O idioma escolhido neste computador. Sem escolha, segue o Windows: português ou, para todos os outros, inglês. */
object Idioma {
    /** O do Windows, guardado antes de o programa trocar o padrão do Java pelo idioma em uso. */
    internal val doComputador: Locale = Locale.getDefault()

    fun inicia(contexto: Context, computador: Locale = doComputador) {
        val salvo = ajustes(contexto).getString("choice", null)
        vale(Language.entries.firstOrNull { it.name == salvo } ?: Language.forDevice(computador))
    }

    fun escolhe(contexto: Context, idioma: Language) {
        ajustes(contexto).edit().putString("choice", idioma.name).apply()
        vale(idioma)
    }

    private fun ajustes(contexto: Context) = contexto.getSharedPreferences("language", Context.MODE_PRIVATE)

    private fun vale(idioma: Language) {
        Texts.language = idioma
        Locale.setDefault(idioma.locale)
    }
}

/** Métrico ou imperial. Sem escolha, segue o país do Windows. */
object Unidades {
    fun inicia(contexto: Context, computador: Locale = Idioma.doComputador) {
        val salvo = ajustes(contexto).getString("choice", null)
        Units.country = computador.country
        Units.system = UnitSystem.entries.firstOrNull { it.name == salvo } ?: UnitSystem.forDevice(computador)
    }

    fun escolhe(contexto: Context, sistema: UnitSystem) {
        ajustes(contexto).edit().putString("choice", sistema.name).apply()
        Units.system = sistema
    }

    private fun ajustes(contexto: Context) = contexto.getSharedPreferences("units", Context.MODE_PRIVATE)
}

/** Como o `tr` do app, para os textos que só existem no computador. */
fun fala(texto: String, vararg args: Any?): String =
    Texts.fill(if (Texts.language == Language.ENGLISH) INGLES[texto] ?: texto else texto, args)

/** Os textos da página ficam em `pagina/ingles.js`. */
internal val INGLES: Map<String, String> = mapOf(
    "Endereço recusado" to "Address refused",
    "Origem recusada" to "Origin refused",
    "Pedido recusado" to "Request refused",
    "Abra o programa Cherokee XJ de novo para ver esta página." to "Open the Cherokee XJ program again to see this page.",
    "Algo deu errado. O registro.txt tem os detalhes." to "Something went wrong. The details are in registro.txt.",
    "Não existe" to "Not found",
    "Falta o nome da leitura" to "The name of the reading is missing",
    "Não achei a porta {0}" to "Port {0} was not found",
    "Esta viagem é curta demais para servir de referência." to "This trip is too short to be the reference.",
    "Não achei esta viagem" to "This trip was not found",
    "Nada gravado da rede do carro ainda" to "Nothing recorded from the car network yet",
    "Pedido grande demais" to "Request too large",
    "Pedido mal escrito" to "Badly written request",
    "Idioma desconhecido" to "Unknown language",
    "Unidade desconhecida" to "Unknown units",
    "Luz da injeção" to "Check engine light",
    "acesa" to "on",
    "apagada" to "off",
    "sim" to "yes",
    "não" to "no",
    "dd/MM/yyyy HH:mm" to "d MMM yyyy, HH:mm",
    "hora" to "time",
    "segundo" to "second",
    "viagem" to "trip",
    "simulada" to "simulated",
    "O celular assumiu a placa, e este programa parou de vigiar o carro. Para voltar, clique em Conectar." to
        "The phone took over the board, and this program stopped watching the car. To come back, click Connect.",
    "Não consegui abrir a porta {0}. Feche outro programa que esteja usando a placa e tente de novo." to
        "Port {0} could not be opened. Close any other program that is using the board and try again.",
    "Ligação cancelada" to "Connection cancelled",
    "Placa na {0}" to "Board on {0}",
    "Placa desconectada" to "Board disconnected",
    "A placa parou de receber" to "The board stopped receiving",
    "Esta versão do programa não tem a leitura {0}." to "This version of the program does not have the reading {0}.",
)

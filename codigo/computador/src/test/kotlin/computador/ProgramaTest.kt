package computador

import android.content.Context
import com.example.agenticcar.data.ObdConnectionState
import com.example.agenticcar.protocol.board.BoardCodec
import com.example.agenticcar.protocol.board.BoardNotice
import com.example.agenticcar.service.SimScenario
import com.example.agenticcar.service.board.BoardTransport
import com.example.agenticcar.service.board.SimulatedBoardTransport
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.example.agenticcar.text.Language
import com.example.agenticcar.text.Texts
import com.example.agenticcar.text.UnitSystem
import com.example.agenticcar.text.Units
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.Socket
import java.util.Locale
import com.example.agenticcar.service.ObdSession
import com.example.agenticcar.service.SimulatedCherokeeLink
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** O programa inteiro, com a placa simulada no lugar da USB. */
class ProgramaTest {
    @get:Rule val pasta = TemporaryFolder()

    private val programa by lazy { Locale.setDefault(Locale.of("pt", "BR")); Programa(pasta.root) }
    private var encerrou = 0
    private val pagina by lazy { Pagina(programa, { encerrou++ }, {}).apply { inicia() } }

    @After fun fecha() {
        Texts.language = Language.PORTUGUESE
        Units.system = UnitSystem.METRIC
        Units.country = "BR"
        pagina.para()
        programa.encerra()
    }

    private class Resposta(val codigo: Int, val cabecalho: String, val corpo: String) {
        val json: JsonObject get() = Json.parseToJsonElement(corpo).jsonObject
    }

    /** HTTP escrito à mão: os clientes prontos não deixam mandar o Host errado. */
    private fun pede(metodo: String, caminho: String, vararg cabecalhos: String, corpo: String = "", host: String = "127.0.0.1:${pagina.numeroDaPorta}"): Resposta =
        Socket("127.0.0.1", pagina.numeroDaPorta).use { s ->
            val linhas = listOf("$metodo $caminho HTTP/1.1", "Host: $host", "Connection: close", "Content-Length: ${corpo.toByteArray().size}") + cabecalhos
            s.getOutputStream().write((linhas.joinToString("\r\n") + "\r\n\r\n" + corpo).toByteArray())
            val t = s.getInputStream().readAllBytes().decodeToString()
            Resposta(t.split(' ')[1].toInt(), t.substringBefore("\r\n\r\n"), t.substringAfter("\r\n\r\n"))
        }

    private val biscoito get() = "Cookie: xj=${pagina.chaveDaTela}"

    private fun esperaAte(segundos: Int = 30, oque: String, pronto: () -> Boolean) {
        val fim = System.currentTimeMillis() + segundos * 1_000
        while (!pronto()) {
            assertTrue("não chegou: $oque", System.currentTimeMillis() < fim)
            Thread.sleep(100)
        }
    }

    @Test fun `so quem abriu o programa ve a tela`() {
        assertEquals(403, pede("GET", "/").codigo)
        assertEquals(403, pede("GET", "/api/estado").codigo)
        assertEquals(403, pede("GET", "/?chave=errada").codigo)
        val r = pede("GET", "/?chave=${pagina.chaveDaTela}")
        assertEquals(200, r.codigo)
        assertTrue(r.cabecalho, "HttpOnly; SameSite=Strict" in r.cabecalho)
        assertEquals(200, pede("GET", "/api/estado", biscoito).codigo)
        // Um site que aponta o próprio nome para 127.0.0.1, ou que pede de outra página.
        assertEquals(403, pede("GET", "/api/estado", biscoito, host = "site.example:${pagina.numeroDaPorta}").codigo)
        assertEquals(403, pede("GET", "/api/estado", biscoito, "Origin: http://site.example").codigo)
        assertEquals(403, pede("POST", "/api/desconectar", biscoito).codigo)
        assertEquals(403, pede("POST", "/api/encerrar", "X-XJ: 1").codigo)
        assertEquals(0, encerrou)
        assertEquals(404, pede("GET", "/../versao.txt", biscoito).codigo)
        assertEquals(413, pede("POST", "/api/conectar", biscoito, "X-XJ: 1", corpo = "x".repeat(100_001)).codigo)
    }

    @Test fun `a chave da ponte e outra`() {
        fun chama(chave: String, nome: String) = pede("POST", "/ponte/chama", "Authorization: Bearer $chave", corpo = """{"name":"$nome"}""")
        assertEquals(403, chama(pagina.chaveDaTela, "list_trips").codigo)
        assertEquals(403, chama("", "list_trips").codigo)
        assertEquals(200, chama(pagina.chaveDaPonte, "list_trips").codigo)
        assertEquals("true", chama(pagina.chaveDaPonte, "apaga_codigos").json["isError"]!!.jsonPrimitive.content)
        assertEquals(403, pede("GET", "/api/estado", "Cookie: xj=${pagina.chaveDaPonte}").codigo)
    }

    @Test fun `da placa ate a tela e o Claude`() {
        pede("POST", "/api/conectar", biscoito, "X-XJ: 1", corpo = """{"onde":"${SimScenario.BOARD.address}"}""").let { assertEquals(it.corpo, 200, it.codigo) }
        esperaAte(oque = "conexão com o carro") { pede("GET", "/api/estado", biscoito).json["situacao"]!!.jsonPrimitive.content == "ligada" }
        esperaAte(oque = "rotação") { pede("GET", "/api/estado", biscoito).json["sinais"]!!.jsonArray.any { it.jsonObject["chave"]!!.jsonPrimitive.content == "rpm" } }
        val estado = pede("GET", "/api/estado", biscoito).json
        assertEquals("true", estado["simulada"]!!.jsonPrimitive.content)
        assertEquals("leitura", estado["chave"]!!.jsonPrimitive.content)

        esperaAte(oque = "viagem guardada na placa") {
            (Json.parseToJsonElement(pede("GET", "/api/viagens", biscoito).corpo) as JsonArray).any { it.jsonObject["daPlaca"]!!.jsonPrimitive.content == "true" }
        }
        val id = (Json.parseToJsonElement(pede("GET", "/api/viagens", biscoito).corpo) as JsonArray)
            .first { it.jsonObject["daPlaca"]!!.jsonPrimitive.content == "true" }.jsonObject["id"]!!.jsonPrimitive.content
        val viagem = pede("GET", "/api/viagem?id=$id", biscoito).json
        assertTrue(viagem["sinais"]!!.jsonArray.size > 5)
        assertTrue("o óleo ouvido na rede entra no check-up", viagem["semResposta"]!!.jsonArray.any { "a placa leu de" in it.jsonPrimitive.content })
        val serie = pede("GET", "/api/serie?id=$id&sinais=12,5", biscoito).json["series"]!!.jsonArray
        assertEquals(2, serie.size)
        assertTrue(serie[0].jsonObject["valores"]!!.jsonArray.count { it.jsonPrimitive.content != "null" } > 500)
        val csv = pede("GET", "/api/viagem.csv?id=$id", biscoito).corpo.lines()
        assertTrue(csv[0], csv[0].startsWith("hora;segundo;Água (°C);"))
        assertTrue("${csv.size} linhas", csv.size > 580)

        esperaAte(oque = "registro da rede no disco") { programa.bruto.latest() != null }
        val texto = runBlocking { programa.ferramentas.chama("get_raw_bus", null) }.toString()
        assertTrue(texto.take(400), "8C" in texto && "byte_max" in texto)
    }

    /** Quinze minutos de carro simulado, gravados como se tivessem acontecido há [dias]. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun viagem(cenario: SimScenario, dias: Int): String {
        val inicio = System.currentTimeMillis() - dias * 86_400_000L
        runTest {
            val carro = SimulatedCherokeeLink(cenario, { currentTime }, Random(1))
            carro.connect(cenario.address)
            withTimeoutOrNull(900_000L) { ObdSession(carro, programa.gravador, cenario.label, true, { currentTime }, { inicio + currentTime }).run {} }
        }
        programa.gravador.onDisconnected(inicio + 900_000L)
        esperaAte(oque = "viagem no disco") { runBlocking { programa.dao.recentTrips(9) }.any { it.id >= inicio && it.endedAt != null } }
        return runBlocking { programa.dao.recentTrips(9) }.first { it.id >= inicio }.id.toString()
    }

    @Test fun `antes e depois do conserto, na tela e no Claude`() {
        pede("GET", "/?chave=${pagina.chaveDaTela}")
        val antes = viagem(SimScenario.BOARD_BEFORE, 3)
        val depois = viagem(SimScenario.BOARD_AFTER, 1)
        fun compara(uma: String, outra: String) = pede("GET", "/api/comparacao?uma=$uma&outra=$outra", biscoito)
        val r = compara(depois, antes)
        assertEquals(r.corpo, 200, r.codigo)
        assertEquals("a mais antiga é a de antes", antes, r.json["antes"]!!.jsonObject["id"]!!.jsonPrimitive.content)
        assertTrue(r.corpo, "Sonda marcando mistura pobre com o pé embaixo" in r.json["sumiu"].toString())
        assertTrue(r.corpo, r.json["faixas"]!!.jsonArray.size >= 3 && r.json["falta"]!!.jsonArray.isNotEmpty())
        assertEquals(400, compara(antes, antes).codigo)
        assertEquals(404, compara(antes, "1").codigo)
        assertEquals(404, compara("", "").codigo)

        val claude = runBlocking { programa.ferramentas.chama("get_comparison", Json.parseToJsonElement("""{"before_trip_id":$antes,"after_trip_id":$depois}""").jsonObject) }.toString()
        assertTrue(claude.take(600), "pedal_down_by_rpm" in claude && "next_suspect" in claude)

        assertEquals(200, pede("POST", "/api/idioma", biscoito, "X-XJ: 1", corpo = """{"idioma":"en"}""").codigo)
        assertEquals(200, pede("POST", "/api/unidades", biscoito, "X-XJ: 1", corpo = """{"unidades":"IMPERIAL"}""").codigo)
        val ingles = compara(antes, depois).corpo
        assertEquals(emptyList<String>(), Regex("[^\"]*([à-úÀ-Ú]|°C|km/h|\\d kPa)[^\"]*").findAll(ingles).map { it.value }.toList())
    }

    @Test fun `em ingles nao sobra portugues`() {
        fun tela() = pede("GET", "/?chave=${pagina.chaveDaTela}").corpo
        fun troca(para: String) = pede("POST", "/api/idioma", biscoito, "X-XJ: 1", corpo = """{"idioma":"$para"}""").codigo
        assertEquals(403, pede("GET", "/ingles.js").codigo)
        assertTrue("lang=\"pt-BR\"" in tela())
        assertEquals(400, troca("xx"))
        assertEquals(200, troca("en"))
        assertTrue("lang=\"en\"" in tela())
        assertEquals("Not found", pede("GET", "/nada", biscoito).json["erro"]!!.jsonPrimitive.content)

        pede("POST", "/api/conectar", biscoito, "X-XJ: 1", corpo = """{"onde":"${SimScenario.BOARD.address}"}""")
        esperaAte(oque = "leituras") { pede("GET", "/api/estado", biscoito).json["sinais"]!!.jsonArray.size > 5 }
        esperaAte(oque = "viagem guardada na placa") { "\"daPlaca\":true" in pede("GET", "/api/viagens", biscoito).corpo }
        val id = Json.parseToJsonElement(pede("GET", "/api/viagens", biscoito).corpo).jsonArray
            .first { it.jsonObject["daPlaca"]!!.jsonPrimitive.content == "true" }.jsonObject["id"]!!.jsonPrimitive.content
        val comAcento = Regex("[^\"]*[à-úÀ-Ú][^\"]*")
        for (caminho in listOf("/api/estado", "/api/viagens", "/api/viagem?id=$id", "/api/serie?id=$id&sinais=12,5")) {
            val sobras = comAcento.findAll(pede("GET", caminho, biscoito).corpo).map { it.value }.filter { it != "Português" }.toList()
            assertEquals(caminho, emptyList<String>(), sobras)
        }
        val csv = pede("GET", "/api/viagem.csv?id=$id", biscoito)
        assertTrue(csv.corpo.take(100), csv.corpo.startsWith("time,second,Coolant (°C),"))
        assertTrue(csv.cabecalho, "filename=\"simulated_" in csv.cabecalho)

        // Com as mensagens marcadas "yes" em vez de "sim", a leitura da rede continua entendendo o registro.
        esperaAte(oque = "registro da rede no disco") { programa.bruto.latest() != null }
        assertTrue("\\\"known\\\":true" in runBlocking { programa.ferramentas.chama("get_raw_bus", null) }.toString())

        // Ao abrir de novo, a escolha vence o idioma do Windows.
        Texts.language = Language.PORTUGUESE
        Idioma.inicia(Context(pasta.root), Locale.of("pt", "BR"))
        assertEquals(Language.ENGLISH, Texts.language)
    }

    @Test fun `imperial vale em tudo o que aparece`() {
        fun troca(para: String) = pede("POST", "/api/unidades", biscoito, "X-XJ: 1", corpo = """{"unidades":"$para"}""").codigo
        pede("GET", "/?chave=${pagina.chaveDaTela}")
        assertEquals(400, troca("xx"))
        assertEquals(200, troca("METRIC"))
        pede("POST", "/api/conectar", biscoito, "X-XJ: 1", corpo = """{"onde":"${SimScenario.BOARD.address}"}""")
        esperaAte(oque = "viagem guardada na placa") { "\"daPlaca\":true" in pede("GET", "/api/viagens", biscoito).corpo }
        fun resumo() = Json.parseToJsonElement(pede("GET", "/api/viagens", biscoito).corpo).jsonArray
            .first { it.jsonObject["daPlaca"]!!.jsonPrimitive.content == "true" }.jsonObject
        fun JsonObject.n(chave: String) = getValue(chave).jsonPrimitive.content.toDouble()
        val metrico = resumo()
        val id = metrico["id"]!!.jsonPrimitive.content
        val aguaMetrica = pede("GET", "/api/serie?id=$id&sinais=5", biscoito).json["series"]!!.jsonArray[0].jsonObject["valores"]!!.jsonArray.map { it.jsonPrimitive.content }

        assertEquals(200, troca("IMPERIAL"))
        assertTrue("data-unidades=\"IMPERIAL\"" in pede("GET", "/", biscoito).corpo)
        val imperial = resumo()
        assertEquals(metrico.n("distancia") / 1.609344, imperial.n("distancia"), 0.001)
        assertEquals(metrico.n("maxVelocidade") / 1.609344, imperial.n("maxVelocidade"), 0.001)
        assertEquals(metrico.n("maxAgua") * 1.8 + 32, imperial.n("maxAgua"), 0.001)
        val agua = pede("GET", "/api/serie?id=$id&sinais=5", biscoito).json["series"]!!.jsonArray[0].jsonObject
        assertEquals("°F", agua["unidade"]!!.jsonPrimitive.content)
        agua["valores"]!!.jsonArray.map { it.jsonPrimitive.content }.zip(aguaMetrica).filter { it.second != "null" }
            .forEach { (f, c) -> assertEquals(c.toDouble() * 1.8 + 32, f.toDouble(), 0.2) }
        val viagem = pede("GET", "/api/viagem?id=$id", biscoito).corpo
        assertTrue("mph" in viagem && "°F" in viagem)
        assertEquals(emptyList<String>(), Regex("[^\"]*(°C|km/h|\\d km\\b|kPa)[^\"]*").findAll(viagem).map { it.value }.toList())
        assertTrue("Água (°F)" in pede("GET", "/api/viagem.csv?id=$id", biscoito).corpo.lines()[0])
        // O que fica gravado e o que o Claude lê continuam em métrico.
        assertTrue("max_speed_kmh\\\":${metrico.n("maxVelocidade")}" in runBlocking { programa.ferramentas.chama("list_trips", null) }.toString())

        Unidades.inicia(Context(pasta.root), Locale.of("pt", "BR"))
        assertEquals("a escolha vence o país", UnitSystem.IMPERIAL, Units.system)
    }

    @Test fun `sem escolha as unidades seguem o pais do Windows`() {
        Unidades.inicia(Context(pasta.root), Locale.US)
        assertEquals(UnitSystem.IMPERIAL, Units.system)
        Unidades.inicia(Context(pasta.root), Locale.of("pt", "BR"))
        assertEquals(UnitSystem.METRIC, Units.system)
    }

    @Test fun `sem escolha segue o Windows`() {
        Idioma.inicia(Context(pasta.root), Locale.of("pt", "PT"))
        assertEquals(Language.PORTUGUESE, Texts.language)
        Idioma.inicia(Context(pasta.root), Locale.GERMANY)
        assertEquals(Language.ENGLISH, Texts.language)
    }

    @Test fun `todo texto tem traducao`() {
        val fontes = File("src/main/kotlin/computador").listFiles()!!.filter { it.name != "Idioma.kt" }.map { it.readText() }
        val usados = fontes.flatMap { f -> Regex("""fala\("([^"]*)"""").findAll(f).map { it.groupValues[1] } }.toSet() + Conexao.CELULAR_ASSUMIU
        assertTrue("${usados.size}", usados.size > 20)
        assertEquals(emptySet<String>(), usados - INGLES.keys)

        val pagina = File("src/main/resources/pagina")
        val frase = """'((?:[^'\\\n]|\\.)*)'"""
        val ingles = Regex("(?m)^  $frase: $frase,$").findAll(File(pagina, "ingles.js").readText()).associate { it.groupValues[1] to it.groupValues[2] }
        val tela = File(pagina, "tela.js").readText()
        val pedidos = Regex("""\bt\($frase""").findAll(tela).map { it.groupValues[1] }.toSet()
        assertTrue("${pedidos.size}", pedidos.size > 80)
        assertEquals(emptySet<String>(), pedidos - ingles.keys)
        val acento = Regex("[à-úÀ-Ú]")
        assertEquals(emptySet<String>(), Regex(frase).findAll(tela).map { it.groupValues[1] }.filter { acento in it }.toSet() - ingles.keys)
        val fixos = Regex(">([^<>]*)<").findAll(File(pagina, "tela.html").readText()).map { it.groupValues[1].trim() }.filter { acento in it }.toSet()
        assertEquals(emptySet<String>(), fixos - ingles.keys)
        val marca = Regex("""\{\d\}""")
        fun marcas(s: String) = marca.findAll(s).map { it.value }.sorted().toList()
        (ingles + INGLES).forEach { (pt, en) -> assertEquals(pt, marcas(pt), marcas(en)) }
    }

    @Test fun `o Claude so tem leituras`() {
        val c = programa.ferramentas.catalogo()
        val nomes = c["ferramentas"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertTrue(nomes.toString(), nomes.all { it.startsWith("get_") || it.startsWith("list_") })
        assertTrue("get_checkup" in nomes && "get_board_status" in nomes && Ferramentas.SO_NO_CELULAR.none { it in nomes })
        val instrucoes = c["instrucoes"]!!.jsonPrimitive.content
        assertTrue("Answer in the language the owner writes in" in instrucoes && "in Portuguese" !in instrucoes)
        assertTrue("in the units the" in instrucoes.replace('\n', ' ') && "in Brazil;" !in instrucoes)
        assertFalse(Regex("LANGUAGE|COUNTRY|PETROL|UNITS").containsMatchIn(instrucoes))
        assertTrue(c["ferramentas"]!!.jsonArray.all { "\"readOnlyHint\":true" in it.toString() })
    }

    @Test fun `fechar a janela so encerra depois de um tempo sem ninguem`() {
        val agora = System.currentTimeMillis()
        pede("GET", "/api/estado", biscoito)
        assertFalse(pagina.sobrando(agora + 3_600_000))
        pede("POST", "/api/fechou", biscoito)
        assertFalse(pagina.sobrando(agora + 30_000))
        assertTrue(pagina.sobrando(agora + 200_000))
        pede("GET", "/api/estado", biscoito)  // era só um F5
        assertFalse(pagina.sobrando(agora + 200_000))
    }

    @Test fun `ajustes voltam ao abrir de novo`() {
        val c = Context(pasta.root)
        c.getSharedPreferences("x", 0).edit().putString("nome", "Jipe: água = boa").putLong("n", 7).remove("nada").apply()
        val p = Context(pasta.root).getSharedPreferences("x", 0)
        assertEquals("Jipe: água = boa", p.getString("nome", null))
        assertEquals(7, p.getLong("n", 0))
        p.edit().clear().putBoolean("b", true).apply()
        assertFalse(Context(pasta.root).getSharedPreferences("x", 0).contains("nome"))
    }

    /** Uma placa que entrega a conversa ao celular quando o teste manda. */
    private class Tomavel(private val de: SimulatedBoardTransport = SimulatedBoardTransport(SimScenario.BOARD)) : BoardTransport by de {
        private val saida = Channel<ByteArray>(Channel.UNLIMITED)
        override val incoming get() = saida
        suspend fun repassa() { for (b in de.incoming) saida.trySend(b); saida.close() }
        fun toma() { saida.trySend(BoardCodec.encode(BoardNotice.FAULT, 1, intArrayOf(0, 0, 0, 0, 0, 5))) }
        override suspend fun connect(address: String) = de.connect(SimScenario.BOARD.address)
    }

    @Test fun `placa tomada pelo celular nao e disputada`() {
        val p = programa
        val abertas = ArrayList<Tomavel>()
        val conexao = p.novaConexao(portas = { listOf(Porta("COM9", "Placa", true)) }) {
            Tomavel().also { t -> abertas += t; p.escopo.launch { t.repassa() } }
        }
        conexao.conecta(null)
        esperaAte(oque = "placa em uso") { p.estado.obd.value is ObdConnectionState.Connected }
        abertas.single().toma()
        esperaAte(oque = "aviso de que o celular assumiu") { conexao.fase == Conexao.Fase.CelularAssumiu }
        Thread.sleep(7_000)
        assertEquals("não tenta de novo sozinho", 1, abertas.size)
        conexao.desconecta()
    }

    @Test fun `sem placa fica procurando e nao toca em outras portas`() {
        var abriu = 0
        val conexao = programa.novaConexao(portas = { listOf(Porta("COM1", "Outra coisa", false)) }) { abriu++; Tomavel() }
        conexao.conecta(null)
        Thread.sleep(3_500)
        assertEquals(Conexao.Fase.Procurando, conexao.fase)
        assertEquals(0, abriu)
        conexao.desconecta()
    }
}

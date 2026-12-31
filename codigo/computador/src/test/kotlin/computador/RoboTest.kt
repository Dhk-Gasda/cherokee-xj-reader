package computador

import android.util.Log
import com.example.agenticcar.protocol.board.BoardCodec
import com.example.agenticcar.protocol.board.BoardDecoder
import com.example.agenticcar.protocol.ccd.CcdDecoder
import com.example.agenticcar.service.SimScenario
import com.example.agenticcar.service.board.BoardTransport
import com.example.agenticcar.service.board.SimulatedBoardTransport
import com.example.agenticcar.service.board.SimulatedTrips
import com.example.agenticcar.text.Language
import com.example.agenticcar.text.Texts
import com.example.agenticcar.text.UnitSystem
import com.example.agenticcar.text.Units
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.Socket
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Um usuário imprevisível, uma placa com defeito e arquivos estragados, contra o programa inteiro.
 * BOT_SECONDS diz por quanto tempo procurar; BOT_SEED escolhe outro caminho.
 */
class RoboTest {
    @get:Rule val pasta = TemporaryFolder()

    private val segundos = System.getenv("BOT_SECONDS")?.toLongOrNull() ?: 10L
    private val semente = System.getenv("BOT_SEED")?.toIntOrNull() ?: 1998

    @Before fun comeca() {
        Locale.setDefault(Locale.of("pt", "BR"))
        Log.iniciaEm(pasta.newFolder("registro"))
    }

    @After fun termina() {
        Texts.language = Language.PORTUGUESE
        Units.system = UnitSystem.METRIC
        Units.country = "BR"
        Log.iniciaEm(pasta.newFolder("depois"))
    }

    private fun erros() = File(pasta.root, "registro/registro.txt").takeIf { it.exists() }?.readText().orEmpty()
        .lineSequence().dropWhile { !Regex("""^\S+ E .*""").matches(it) }.take(25).joinToString("\n")

    private fun manda(porta: Int, cru: ByteArray): String = Socket("127.0.0.1", porta).use { s ->
        s.soTimeout = 30_000
        s.getOutputStream().write(cru)
        runCatching { s.shutdownOutput() }
        // Recusar um pedido estragado cortando a ligação também vale.
        try { s.getInputStream().readAllBytes().decodeToString() } catch (e: java.net.SocketException) { "" }
    }

    private class Tela(val pagina: Pagina, val r: Random, val mandaCru: (Int, ByteArray) -> String) {
        val vistos = sortedMapOf<Int, Int>()

        fun pede(metodo: String, caminho: String, corpo: String = "", chave: String? = null): String {
            val quem = if (chave != null) "Authorization: Bearer $chave" else "Cookie: xj=${pagina.chaveDaTela}\r\nX-XJ: 1"
            val texto = mandaCru(
                pagina.numeroDaPorta,
                ("$metodo $caminho HTTP/1.1\r\nHost: 127.0.0.1:${pagina.numeroDaPorta}\r\nConnection: close\r\n$quem\r\n" +
                    "Content-Length: ${corpo.toByteArray().size}\r\n\r\n$corpo").toByteArray(),
            )
            val codigo = texto.split(' ').getOrNull(1)?.toIntOrNull() ?: -1
            vistos.merge(codigo, 1, Int::plus)
            assertTrue("$metodo $caminho $corpo respondeu ${texto.take(600)}", codigo in setOf(200, 400, 403, 404, 405, 413))
            val conteudo = texto.substringAfter("\r\n\r\n")
            if ("application/json" in texto.substringBefore("\r\n\r\n")) {
                val j = Json.parseToJsonElement(conteudo)
                // Ao Claude, a resposta de erro repete o que foi pedido; só a leitura em si é conferida.
                if (!caminho.startsWith("/ponte/")) confere("$metodo $caminho", j)
                else if (codigo == 200) j.jsonObject["content"]!!.jsonArray.map { it.jsonObject["text"]!!.jsonPrimitive.content }.filter { it.startsWith("{") }
                    .forEach { numeros("$corpo", Json.parseToJsonElement(it)) }
            }
            else if (".csv" in caminho && codigo == 200 && "rede" !in caminho) {
                assertNull("$caminho ${conteudo.take(500)}", BOBAGEM.find(conteudo))
                val sep = if (Texts.language == Language.ENGLISH) ',' else ';'
                val linhas = conteudo.lines().filter { it.isNotEmpty() }
                if (sep == ';') assertEquals(caminho, 1, linhas.map { l -> l.count { it == sep } }.toSet().size)
            }
            return if (codigo == 200) conteudo else ""
        }

        /** Nada de NaN nem de marca de texto por preencher, em lugar nenhum da resposta. */
        private fun confere(oque: String, j: JsonElement): Unit = when (j) {
            is JsonObject -> j.values.forEach { confere(oque, it) }
            is JsonArray -> j.forEach { confere(oque, it) }
            is JsonPrimitive -> if (j.isString) assertNull("$oque: ${j.content.take(300)}", BOBAGEM.find(j.content)) else numeros(oque, j)
        }

        private fun numeros(oque: String, j: JsonElement): Unit = when (j) {
            is JsonObject -> j.values.forEach { numeros(oque, it) }
            is JsonArray -> j.forEach { numeros(oque, it) }
            is JsonPrimitive ->
                assertTrue("$oque: ${j.content}", j.isString || j.content in setOf("null", "true", "false") || j.content.toDoubleOrNull()?.isFinite() == true)
        }

        val textos = listOf("", " ", "0", "-1", "9223372036854775807", "1e400", "NaN", "%", "%zz", "%00", "../../registro.txt", "null", "ação", "'; drop table trips;--", "x".repeat(3_000), "12,5,13,99999,-4,,,12", "E4", "0xE4")

        fun viagens(): List<String> = pede("GET", "/api/viagens").let { t ->
            if (t.isEmpty()) emptyList() else Json.parseToJsonElement(t).jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }
        }

        fun id() = if (r.nextInt(4) == 0) textos.random(r).filter { it > ' ' && it.code < 127 } else viagens().randomOrNull(r) ?: "1"
        fun sinais() = if (r.nextInt(3) == 0) textos.random(r).filter { it > ' ' && it.code < 127 } else List(r.nextInt(1, 12)) { listOf(12, 13, 5, 0x142, 4, 6, 7, 200, 5000).random(r) }.joinToString(",")

        fun leitura() {
            when (r.nextInt(10)) {
                8 -> pede("GET", "/api/comparacao?uma=${id()}&outra=${id()}")
                0, 1, 2 -> pede("GET", "/api/estado")
                3 -> pede("GET", "/api/viagem?id=${id()}")
                4 -> pede("GET", "/api/serie?id=${id()}&sinais=${sinais()}")
                5 -> pede("GET", "/api/viagem.csv?id=${id()}")
                6 -> pede("GET", "/api/rede.csv")
                7 -> pede("GET", listOf("/", "/tela.js", "/ingles.js", "/tela.css", "/icone.svg", "/nada", "//", "/api", "/api/../tela.js", "/pagina/tela.html").random(r))
                else -> pede(listOf("PUT", "DELETE", "HEAD", "OPTIONS").random(r).let { if (it == "HEAD") "PUT" else it }, "/api/estado")
            }
        }

        fun escolha() {
            fun lixo() = when (r.nextInt(4)) {
                0 -> "\"" + textos.random(r).replace("\\", "") + "\""
                1 -> "[1,{\"a\":null}]"
                2 -> "12.5"
                else -> "null"
            }
            when (r.nextInt(6)) {
                0 -> pede("POST", "/api/idioma", """{"idioma":${if (r.nextBoolean()) "\"" + Language.entries.random(r).tag + "\"" else lixo()}}""")
                1 -> pede("POST", "/api/unidades", """{"unidades":${if (r.nextBoolean()) "\"" + UnitSystem.entries.random(r).name + "\"" else lixo()}}""")
                2 -> pede("POST", "/api/silenciar")
                3 -> pede("POST", "/api/normal", """{"viagem":${if (r.nextBoolean()) "\"" + id() + "\"" else lixo()}}""")
                4 -> pede("POST", listOf("/api/idioma", "/api/normal", "/api/nada", "/api/unidades").random(r), listOf("{", "[]", "\u0000", "{\"idioma\":", "null", "\"a\"", "[".repeat(20_000)).random(r))
                else -> pede("POST", "/api/fechou")
            }
        }

        fun claude(ferramentas: JsonArray) {
            val f = ferramentas.random(r).jsonObject
            val campos = (f["inputSchema"]?.jsonObject?.get("properties") as? JsonObject)?.keys.orEmpty().filter { r.nextInt(3) > 0 }
            fun valor(nome: String): String = when (r.nextInt(6)) {
                0 -> "\"" + textos.random(r) + "\""
                1 -> listOf("null", "[]", "{}", "true", "[1,\"a\",null]").random(r)
                2 -> listOf("-1", "0", "1e300", "99999999999999999999", "0.5").random(r)
                3 -> listOf("[\"rpm\",\"coolant_temp\"]", "[\"rpm\"]", "\"rpm\"", "[\"speed\",\"nada\"]").random(r)
                else -> if ("trip" in nome || nome == "id") id().let { if (it.toLongOrNull() != null) it else "\"$it\"" } else "\"${r.nextInt(500)}\""
            }
            val nome = if (r.nextInt(30) == 0) textos.random(r) else f["name"]!!.jsonPrimitive.content
            pede("POST", "/ponte/chama", """{"name":"$nome","arguments":{${campos.joinToString(",") { "\"$it\":${valor(it)}" }}}}""", pagina.chaveDaPonte)
        }
    }

    /** Entre o programa e a placa: perde, estraga, repete e corta, ou põe valores absurdos em mensagens bem formadas. */
    private class CaboRuim(val r: Random, val de: SimulatedBoardTransport) : BoardTransport by de {
        private val saida = Channel<ByteArray>(Channel.UNLIMITED)
        override val incoming get() = saida
        private val mal = r.nextInt(1, 30)
        private val leitor = BoardDecoder()
        override suspend fun connect(address: String): String {
            if (r.nextInt(6) == 0) throw IOException("porta ocupada")
            return de.connect(SimScenario.BOARD.address)
        }
        suspend fun leva() {
            for (pedaco in de.incoming) for (q in leitor.feed(pedaco)) {
                var b = BoardCodec.encode(q.type, q.seq, q.data)
                if (r.nextInt(100) < mal) when (r.nextInt(8)) {
                    0 -> continue
                    1 -> b = b.copyOf(r.nextInt(b.size))
                    2 -> b[r.nextInt(b.size)] = r.nextInt().toByte()
                    3 -> saida.trySend(b)
                    4 -> saida.trySend(r.nextBytes(r.nextInt(80)))
                    5 -> b = BoardCodec.encode(q.type, q.seq, q.data.copyOf(r.nextInt(q.data.size + 1)))
                    6 -> b = BoardCodec.encode(q.type, q.seq, q.data.copyOf().also { d -> if (d.isNotEmpty()) d[r.nextInt(d.size)] = r.nextInt(256) })
                    else -> if (q.type == 0x41 && q.data.size > 6) {
                        val corpo = intArrayOf(CcdDecoder.ids.random(r)) + IntArray(r.nextInt(1, 6)) { listOf(0, 0xFF, r.nextInt(256)).random(r) }
                        b = BoardCodec.encode(q.type, q.seq, q.data.copyOf(5) + corpo + (corpo.sum() and 0xFF))
                    } else if (r.nextInt(40) == 0) de.close()
                }
                saida.trySend(b)
            }
            saida.close()
        }
    }

    @Test fun `usuario imprevisivel com placa ruim`() {
        val programa = Programa(pasta.newFolder("casa"))
        var encerrou = 0
        val pagina = Pagina(programa, { encerrou++ }, {}).apply { inicia() }
        val r = Random(semente)
        val perdido = AtomicReference<Throwable>()
        val antes = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> perdido.compareAndSet(null, e) }
        var ligacoes = 0
        val viagens = runBlocking { SimulatedTrips.sample() }
        val conexao = programa.novaConexao(portas = { if (r.nextInt(8) == 0) emptyList() else listOf(Porta("COM9", "Placa", true)) }) {
            ligacoes++
            val semente = r.nextInt()
            CaboRuim(Random(semente), SimulatedBoardTransport(SimScenario.entries.filter { it.board }.random(r), trips = viagens))
                .also { programa.escopo.launch { it.leva() } }
        }
        val ferramentas = programa.ferramentas.catalogo()["ferramentas"]!!.jsonArray
        val telas = ArrayList<Tela>()
        try {
            conexao.conecta(null)
            val fim = System.currentTimeMillis() + segundos * 1_000
            // Duas abas abertas e o Claude perguntando ao mesmo tempo.
            val abas = List(3) { n ->
                val tela = Tela(pagina, Random(semente * 10 + n), ::manda).also(telas::add)
                thread {
                    try {
                        while (System.currentTimeMillis() < fim && perdido.get() == null) {
                            if (n == 2) tela.claude(ferramentas) else if (tela.r.nextInt(6) == 0) tela.escolha() else tela.leitura()
                        }
                    } catch (e: Throwable) {
                        perdido.compareAndSet(null, e)
                    }
                }
            }
            while (System.currentTimeMillis() < fim && perdido.get() == null) {
                Thread.sleep(r.nextLong(50, 6_000))
                if (r.nextInt(3) == 0) conexao.desconecta()
                if (r.nextInt(6) > 0) conexao.conecta(null)
            }
            abas.forEach { it.join(40_000) }
            assertTrue("alguma aba travou", abas.none { it.isAlive })
            perdido.get()?.let { throw AssertionError("semente $semente", it) }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(antes)
            conexao.desconecta()
            pagina.para()
            programa.encerra()
        }
        assertEquals("erros no registro", "", erros())
        assertEquals(0, encerrou)
        println("BOT computador: $ligacoes ligações, respostas ${telas.map { it.vistos }}")
    }

    @Test fun `pedidos sem pe nem cabeca`() {
        val programa = Programa(pasta.newFolder("casa"))
        val pagina = Pagina(programa, {}, {}).apply { inicia() }
        val r = Random(semente)
        var n = 0
        try {
            val fim = System.currentTimeMillis() + segundos * 200
            while (System.currentTimeMillis() < fim) {
                val certo = "GET /api/estado HTTP/1.1\r\nHost: 127.0.0.1:${pagina.numeroDaPorta}\r\nConnection: close\r\n\r\n".toByteArray()
                val cru = if (r.nextInt(5) == 0) r.nextBytes(r.nextInt(1, 400)) else certo.also { b -> repeat(r.nextInt(1, 6)) { b[r.nextInt(b.size)] = r.nextInt().toByte() } }
                val volta = manda(pagina.numeroDaPorta, cru)
                assertTrue("semente $semente: deixou passar sem chave", " 200 " !in volta.lineSequence().first())
                n++
            }
            assertTrue(Tela(pagina, r, ::manda).pede("GET", "/api/estado").isNotEmpty())
        } finally {
            pagina.para()
            programa.encerra()
        }
        println("BOT pedidos: $n")
    }

    /** Falta de energia, antivírus ou disco cheio: qualquer arquivo pode voltar cortado ou com lixo, e o programa precisa abrir. */
    @Test fun `abre com arquivos estragados`() {
        val r = Random(semente)
        val casa = pasta.newFolder("casa")
        Programa(casa).apply {
            falaEm(Language.PORTUGUESE)
            medeEm(UnitSystem.METRIC)
            conexao.conecta(SimScenario.BOARD.address)
            val ate = System.currentTimeMillis() + 20_000
            while (conexao.viagensTrazidas == 0 && System.currentTimeMillis() < ate) Thread.sleep(100)
            Thread.sleep(3_000)
            encerra()
        }
        val fim = System.currentTimeMillis() + segundos * 1_000
        var n = 0
        while (n < 3 || System.currentTimeMillis() < fim) {
            val copia = File(pasta.root, "copia$n")
            casa.copyRecursively(copia)
            val alvo = copia.walk().filter { it.isFile }.toList().random(r)
            val b = alvo.readBytes()
            val como = r.nextInt(4)
            when (como) {
                0 -> alvo.writeBytes(b.copyOf(if (b.isEmpty()) 0 else r.nextInt(b.size)))
                1 -> alvo.writeBytes(b.also { x -> if (x.isNotEmpty()) repeat(r.nextInt(1, 200)) { x[r.nextInt(x.size)] = r.nextInt().toByte() } })
                2 -> alvo.writeBytes(ByteArray(b.size))
                else -> alvo.writeBytes(r.nextBytes(500))
            }
            val onde = "semente $semente, volta $n, ${alvo.relativeTo(copia)} ($como)"
            try {
                val p = Programa(copia)
                val pagina = Pagina(p, {}, {}).apply { inicia() }
                val tela = Tela(pagina, r, ::manda)
                tela.pede("GET", "/api/estado")
                tela.viagens().forEach { tela.pede("GET", "/api/viagem?id=$it"); tela.pede("GET", "/api/viagem.csv?id=$it") }
                pagina.para()
                p.encerra()
            } catch (e: Throwable) {
                throw AssertionError(onde + "\n" + erros(), e)
            }
            copia.deleteRecursively()
            n++
        }
        println("BOT arquivos: $n")
    }

    private companion object {
        val BOBAGEM = Regex("""\bNaN\b|Infinity|∞|\bnull\b|\{\d\}|%[sd]\b""")
    }
}

package computador

import android.content.res.Resources
import android.util.Log
import com.example.agenticcar.alerts.AlertLevel
import com.example.agenticcar.checkup.BandStats
import com.example.agenticcar.checkup.CannotCompare
import com.example.agenticcar.checkup.Comparison
import com.example.agenticcar.checkup.RegimeStats
import com.example.agenticcar.checkup.SimpleTest
import com.example.agenticcar.data.BoardMode
import com.example.agenticcar.data.ObdConnectionState
import com.example.agenticcar.data.db.TripEntity
import com.example.agenticcar.data.recording.BlockCodec.Point
import com.example.agenticcar.data.recording.BoardTripImporter
import com.example.agenticcar.diary.Csv
import com.example.agenticcar.protocol.mcp.TelemetryQueries
import com.example.agenticcar.protocol.obd.PidCatalog
import com.example.agenticcar.service.SimScenario
import com.example.agenticcar.ui.alerts.message
import com.example.agenticcar.text.Language
import com.example.agenticcar.text.Texts
import com.example.agenticcar.text.UnitSystem
import com.example.agenticcar.text.Units
import com.example.agenticcar.ui.board.SignalStyle
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/**
 * A tela e a porta de entrada da ponte do Claude, só para este computador.
 *
 * Qualquer site aberto no navegador consegue tentar falar com 127.0.0.1. Por isso tudo exige uma chave sorteada a cada
 * abertura, o endereço exato no pedido e, para mudar algo, um cabeçalho que outro site não pode mandar.
 */
class Pagina(private val programa: Programa, private val aoEncerrar: () -> Unit, private val aoAbrir: () -> Unit) {
    val chaveDaTela = sorteia()
    val chaveDaPonte = sorteia()
    private val servidor = HttpServer.create(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), 0), 0)
    val numeroDaPorta: Int get() = servidor.address.port
    val endereco get() = "http://127.0.0.1:$numeroDaPorta/?chave=$chaveDaTela"

    @Volatile private var ultimaTela = System.currentTimeMillis()
    @Volatile private var telaFechou = false
    @Volatile private var ultimoClaude = 0L

    private val textos = Resources()

    fun inicia() {
        servidor.executor = Executors.newCachedThreadPool { r -> Thread(r, "pagina").apply { isDaemon = true } }
        servidor.createContext("/") { x -> x.use { atendeSeguro(it) } }
        servidor.start()
    }

    fun para() = servidor.stop(0)

    /** Ninguém olhando, nenhuma viagem em andamento e o Claude sem perguntar há dez minutos. */
    fun sobrando(agora: Long = System.currentTimeMillis()): Boolean =
        telaFechou && agora - ultimaTela > 90_000 && agora - ultimoClaude > 600_000 &&
            !programa.estado.metrics.value.tripActive && !programa.conexao.trazendo

    private class Recusa(val codigo: Int, mensagem: String) : Exception(mensagem)

    private fun atendeSeguro(x: HttpExchange) {
        try {
            atende(x)
        } catch (e: Recusa) {
            manda(x, e.codigo, "application/json", buildJsonObject { put("erro", e.message) }.toString().toByteArray())
        } catch (e: IOException) {
            Log.i("Pagina", "conexão interrompida: ${e.message}")
        } catch (e: Exception) {
            Log.e("Pagina", x.requestURI.path, e)
            runCatching { manda(x, 500, "application/json", buildJsonObject { put("erro", fala("Algo deu errado. O registro.txt tem os detalhes.")) }.toString().toByteArray()) }
        }
    }

    private fun atende(x: HttpExchange) {
        val aqui = "127.0.0.1:$numeroDaPorta"
        if (x.requestHeaders.getFirst("Host") != aqui) throw Recusa(403, fala("Endereço recusado"))
        x.requestHeaders.getFirst("Origin")?.let { if (it != "http://$aqui") throw Recusa(403, fala("Origem recusada")) }
        val caminho = x.requestURI.path
        val q = perguntas(x)
        if (caminho.startsWith("/ponte/")) return ponte(x, caminho)

        if (caminho == "/" && iguais(q["chave"], chaveDaTela)) {
            x.responseHeaders.add("Set-Cookie", "xj=$chaveDaTela; HttpOnly; SameSite=Strict; Path=/")
        } else if (!iguais(biscoito(x), chaveDaTela)) {
            throw Recusa(403, fala("Abra o programa Cherokee XJ de novo para ver esta página."))
        }
        ultimaTela = System.currentTimeMillis()
        if (x.requestMethod == "POST") {
            if (caminho == "/api/fechou") {
                telaFechou = true
                return vazio(x)
            }
            if (x.requestHeaders.getFirst("X-XJ") != "1") throw Recusa(403, fala("Pedido recusado"))
            return muda(x, caminho, corpo(x))
        }
        if (x.requestMethod != "GET") throw Recusa(405, fala("Pedido recusado"))
        telaFechou = false
        when (caminho) {
            "/" -> manda(x, 200, "text/html; charset=utf-8", recurso("tela.html").decodeToString().replace("lang=\"pt-BR\"", "lang=\"${Texts.language.tag}\" data-unidades=\"${Units.system.name}\"").toByteArray())
            "/tela.js" -> arquivo(x, "tela.js", "text/javascript; charset=utf-8")
            "/ingles.js" -> arquivo(x, "ingles.js", "text/javascript; charset=utf-8")
            "/tela.css" -> arquivo(x, "tela.css", "text/css; charset=utf-8")
            "/icone.svg" -> arquivo(x, "icone.svg", "image/svg+xml")
            "/api/estado" -> json(x, estado())
            "/api/viagens" -> json(x, runBlocking { viagens() })
            "/api/viagem" -> json(x, runBlocking { viagem(q) })
            "/api/comparacao" -> json(x, runBlocking { comparacao(q) })
            "/api/serie" -> json(x, runBlocking { serie(q) })
            "/api/viagem.csv" -> runBlocking { csv(x, q) }
            "/api/rede.csv" -> rede(x)
            "/api/claude" -> json(x, Claude.situacao())
            else -> throw Recusa(404, fala("Não existe"))
        }
    }

    // region a ponte do Claude

    private fun ponte(x: HttpExchange, caminho: String) {
        if (x.requestMethod != "POST" || !iguais(x.requestHeaders.getFirst("Authorization"), "Bearer $chaveDaPonte")) throw Recusa(403, fala("Pedido recusado"))
        when (caminho) {
            "/ponte/abrir" -> {
                aoAbrir()
                vazio(x)
            }
            "/ponte/chama" -> {
                ultimoClaude = System.currentTimeMillis()
                val p = corpo(x)
                val nome = (p["name"] as? JsonPrimitive)?.contentOrNull ?: throw Recusa(400, fala("Falta o nome da leitura"))
                json(x, runBlocking { programa.ferramentas.chama(nome, p["arguments"] as? JsonObject) })
            }
            else -> throw Recusa(404, fala("Não existe"))
        }
    }

    // endregion

    private fun muda(x: HttpExchange, caminho: String, p: JsonObject) {
        fun campo(n: String) = (p[n] as? JsonPrimitive)?.contentOrNull
        when (caminho) {
            "/api/conectar" -> {
                val onde = campo("onde")
                if (onde != null && SimScenario.byAddress(onde)?.board != true && PlacaUsb.portas().none { it.nome == onde }) {
                    throw Recusa(400, fala("Não achei a porta {0}", onde))
                }
                programa.conexao.conecta(onde)
            }
            "/api/desconectar" -> programa.conexao.desconecta()
            "/api/idioma" -> programa.falaEm(Language.entries.firstOrNull { it.tag == campo("idioma") } ?: throw Recusa(400, fala("Idioma desconhecido")))
            "/api/unidades" -> programa.medeEm(UnitSystem.entries.firstOrNull { it.name == campo("unidades") } ?: throw Recusa(400, fala("Unidade desconhecida")))
            "/api/silenciar" -> programa.alarmes.silence()
            "/api/normal" -> {
                val v = runBlocking { viagemDe(campo("viagem")) }
                if (!runBlocking { programa.checkup.markAsNormal(v) }) throw Recusa(400, fala("Esta viagem é curta demais para servir de referência."))
            }
            "/api/encerrar" -> {
                vazio(x)
                aoEncerrar()
                return
            }
            else -> throw Recusa(404, fala("Não existe"))
        }
        vazio(x)
    }

    // region o que a tela mostra

    private fun estado(): JsonObject = buildJsonObject {
        val c = programa.conexao
        val obd = programa.estado.obd.value
        put("versao", Programa.versao)
        put("situacao", when (val f = c.fase) {
            Conexao.Fase.Parada -> "parada"
            Conexao.Fase.Procurando -> "procurando"
            Conexao.Fase.CelularAssumiu -> "celular"
            is Conexao.Fase.EmUso -> {
                put("onde", f.onde)
                put("simulada", f.simulada)
                when (obd) {
                    is ObdConnectionState.Connected -> "ligada"
                    is ObdConnectionState.Error -> "erro"
                    else -> "ligando"
                }
            }
        })
        (obd as? ObdConnectionState.Error)?.let { put("erro", it.message) }
        put("chave", when (programa.estado.boardMode.value) {
            BoardMode.READ_ONLY -> "leitura"
            BoardMode.WRITING_ENABLED -> "gravar"
            else -> null
        })
        put("separadas", programa.viagensSeparadas)
        put("trazendo", c.trazendo)
        put("trazidas", c.viagensTrazidas)
        val m = programa.estado.metrics.value
        put("viagem", m.tripStartedAt.takeIf { m.tripActive })
        val r = programa.estado.recorder.value
        if (r.sessionActive) {
            put("codigos", (r.dtcStored + r.dtcPending).distinct().size)
        }
        val a = programa.alarmes.state.value
        putJsonArray("alertas") {
            a.active.forEach {
                val t = it.message(textos)
                addJsonObject {
                    put("titulo", t.title)
                    put("oque", t.action)
                    put("critico", it.level == AlertLevel.CRITICAL)
                }
            }
        }
        put("silenciado", a.silenced)
        programa.apito.toque.value.let { t -> putJsonObject("toque") { put("n", t.numero); put("critico", t.critico) } }
        val vivos = programa.estado.liveSignals.value
        putJsonArray("sinais") {
            vivos.keys.filter { it < PidCatalog.RAW_ID_BASE || it >= PidCatalog.ID_GPS_LATITUDE }.sortedBy(::ordem).forEach { id ->
                val d = PidCatalog.signal(id) ?: return@forEach
                if (d.unit in SO_PARA_MAQUINA) return@forEach
                addJsonObject {
                    put("id", id)
                    put("chave", d.key)
                    put("nome", if (id == PidCatalog.ID_MIL) fala("Luz da injeção") else SignalStyle.label(id))
                    put("valor", valor(id, d.unit, vivos.getValue(id)))
                    put("unidade", SignalStyle.unit(id))
                }
            }
        }
        putJsonArray("idiomas") {
            Language.entries.forEach { i -> addJsonObject { put("codigo", i.tag); put("nome", i.label) } }
        }
        putJsonArray("unidades") {
            UnitSystem.entries.forEach { u -> addJsonObject { put("codigo", u.name); put("nome", u.label) } }
        }
        putJsonArray("portas") {
            PlacaUsb.portas().forEach { p -> addJsonObject { put("nome", p.nome); put("descricao", p.descricao); put("placa", p.placa) } }
        }
        putJsonArray("simulacoes") {
            SimScenario.entries.filter { it.board }.forEach { s -> addJsonObject { put("nome", s.address); put("descricao", s.label) } }
        }
        put("rede", programa.bruto.latest()?.name)
    }

    private fun valor(id: Int, unidade: String, v: Double): String = when {
        id == PidCatalog.ID_MIL -> fala(if (v >= 0.5) "acesa" else "apagada")
        unidade == "bool" -> fala(if (v >= 0.5) "sim" else "não")
        !v.isFinite() -> "—"
        else -> "%.${casas(id).coerceAtMost(3)}f".format(SignalStyle.shown(id, v))
    }

    private suspend fun viagens(): JsonElement = buildJsonArray {
        programa.dao.recentTrips(300).forEach { add(resumo(it)) }
    }

    private fun resumo(v: TripEntity) = buildJsonObject {
        put("id", v.id)
        put("inicio", local(v.id, fala("dd/MM/yyyy HH:mm")))
        put("minutos", programa.consultas.tripEndMs(v) / 60_000.0)
        put("distancia", mostrado(v.distanceKm, "km"))
        put("maxVelocidade", mostrado(v.maxSpeedKmh, "km/h"))
        put("maxRpm", v.maxRpm)
        put("maxAgua", mostrado(v.maxCoolantC, "°C"))
        put("simulada", v.simulated)
        put("daPlaca", BoardTripImporter.fromBoard(v))
        put("dataIncerta", BoardTripImporter.dateUnknown(v))
        put("emAndamento", v.endedAt == null)
    }

    private suspend fun viagemDe(texto: String?): TripEntity =
        texto?.toLongOrNull()?.let { programa.dao.trip(it) } ?: throw Recusa(404, fala("Não achei esta viagem"))

    private suspend fun viagem(q: Map<String, String>): JsonObject {
        val v = viagemDe(q["id"])
        val r = programa.checkup.check(v)
        val sinais = sinaisDe(v).sortedBy(::ordem)
        return buildJsonObject {
            put("resumo", resumo(v))
            put("normal", programa.checkup.normalTripId(v) == v.id)
            putJsonArray("achados") {
                r.findings.forEach { f ->
                    addJsonObject {
                        put("gravidade", f.severity.name)
                        put("titulo", f.title)
                        put("visto", f.evidence)
                        put("direto", f.direct)
                        putJsonArray("conferir") { f.checks.forEach { add(it) } }
                        put("teste", SimpleTest.of(f))
                    }
                }
            }
            putJsonArray("bem") { r.fine.forEach { add(it) } }
            putJsonArray("semResposta") { r.unanswered.forEach { add(it) } }
            putJsonArray("modulo") { r.module.forEach { add(it) } }
            putJsonArray("situacoes") { r.regimes.forEach { add(situacao(it)) } }
            put("texto", programa.checkup.text(v, r))
            putJsonArray("sinais") {
                sinais.forEach { id ->
                    addJsonObject {
                        put("id", id)
                        put("nome", SignalStyle.label(id))
                        put("unidade", SignalStyle.unit(id))
                    }
                }
            }
        }
    }

    /** A mais antiga das duas é sempre a de antes. */
    private suspend fun comparacao(q: Map<String, String>): JsonObject {
        val c = try { programa.checkup.compare(viagemDe(q["uma"]), viagemDe(q["outra"])) } catch (e: CannotCompare) { throw Recusa(400, e.message.orEmpty()) }
        val r = c.report
        return buildJsonObject {
            put("antes", resumo(c.before))
            put("depois", resumo(c.after))
            put("resultado", r.verdict.label)
            r.suspect?.let { s ->
                putJsonObject("suspeito") {
                    put("gravidade", s.severity.name)
                    put("titulo", s.title)
                    put("visto", s.evidence)
                    put("direto", s.direct)
                    put("teste", r.test)
                }
            }
            putJsonArray("sumiu") { r.gone.forEach { add(it.title) } }
            putJsonArray("mudancas") {
                r.changes.forEach { m ->
                    addJsonObject {
                        put("sentido", m.trend.name)
                        put("titulo", m.title)
                        put("visto", m.evidence)
                    }
                }
            }
            put("segundosAntes", r.secondsBefore)
            put("segundosDepois", r.secondsAfter)
            putJsonArray("faixas") {
                r.bands.forEach { b ->
                    addJsonArray {
                        add(Comparison.rpm(b))
                        fun par(unidade: String, casas: Int, valor: (BandStats) -> Double?) =
                            add(Comparison.share(b.before?.let(valor), unidade, casas) + " → " + Comparison.share(b.after?.let(valor), unidade, casas))
                        par("kPa", 0) { it.mapKpa }
                        par("V", 2) { it.oxygenV }
                        par("°", 0) { it.timingDeg }
                    }
                }
            }
            putJsonArray("falta") { r.remaining.forEach { add(it) } }
            putJsonArray("cuidados") { r.notes.forEach { add(it) } }
            put("texto", programa.checkup.text(c))
        }
    }

    private fun mostrado(v: Double?, unidade: String): Double? = v?.let { Units.shown(it, unidade) }

    private fun situacao(s: RegimeStats) = buildJsonObject {
        put("nome", s.regime.label)
        put("segundos", s.seconds)
        put("rpm", s.rpm)
        put("agua", mostrado(s.coolantC, "°C"))
        put("volts", s.volts)
        put("ajuste", s.trimPct)
        put("coletor", mostrado(s.mapKpa, "kPa"))
    }

    /** O que muda ao longo da viagem e tem significado conhecido, como no CSV do app. */
    private suspend fun sinaisDe(v: TripEntity): List<Int> {
        val gravados = programa.dao.tripStats(v.id).map { it.signalId }
        return gravados.filter(PidCatalog::inTripTable)
    }

    private suspend fun serie(q: Map<String, String>): JsonObject {
        val v = viagemDe(q["id"])
        val ids = q["sinais"].orEmpty().split(',').mapNotNull { it.toIntOrNull() }.take(8)
        val fim = programa.consultas.tripEndMs(v).coerceAtLeast(1_000)
        val pontos = (fim / 1_000).coerceIn(2, 600)
        val series = programa.consultas.series(v.id, ids, 0, fim + 1)
        return buildJsonObject {
            put("inicio", v.id)
            put("passoMs", fim.toDouble() / pontos)
            putJsonArray("series") {
                ids.forEach { id ->
                    val casas = casas(id)
                    addJsonObject {
                        put("id", id)
                        put("nome", SignalStyle.label(id))
                        put("unidade", SignalStyle.unit(id))
                        put("casas", casas)
                        putJsonArray("valores") {
                            TelemetryQueries.resample(series[id].orEmpty(), 0, fim, pontos, "mean").forEach { x ->
                                add(x?.let { ObdNumero.arredonda(SignalStyle.shown(id, it), casas + 1) })
                            }
                        }
                    }
                }
            }
        }
    }

    // endregion

    // region arquivos para salvar

    private suspend fun csv(x: HttpExchange, q: Map<String, String>) {
        val v = viagemDe(q["id"])
        val fim = programa.consultas.tripEndMs(v)
        val series = programa.consultas.series(v.id, sinaisDe(v), 0, fim + 1)
        val nome = "${fala(if (v.simulated) "simulada" else "viagem")}_${local(v.id, "yyyy-MM-dd_HHmm")}.csv"
        anexo(x, nome, texto(v.id, fim, series).toByteArray())
    }

    private fun rede(x: HttpExchange) {
        val f = programa.bruto.latest() ?: throw Recusa(404, fala("Nada gravado da rede do carro ainda"))
        anexo(x, f.name, f.readBytes())
    }

    // endregion

    // region HTTP

    private fun arquivo(x: HttpExchange, nome: String, tipo: String) =
        manda(x, 200, tipo, recurso(nome))

    private fun recurso(nome: String) = Pagina::class.java.getResourceAsStream("/pagina/$nome")!!.use { it.readBytes() }

    private fun anexo(x: HttpExchange, nome: String, b: ByteArray) {
        x.responseHeaders.add("Content-Disposition", "attachment; filename=\"$nome\"")
        manda(x, 200, "text/csv; charset=utf-8", b)
    }

    private fun json(x: HttpExchange, j: JsonElement) = manda(x, 200, "application/json; charset=utf-8", j.toString().toByteArray())

    private fun vazio(x: HttpExchange) = manda(x, 200, "application/json", "{}".toByteArray())

    private fun manda(x: HttpExchange, codigo: Int, tipo: String, b: ByteArray) {
        x.responseHeaders.apply {
            add("Content-Type", tipo)
            add("Cache-Control", "no-store")
            add("X-Content-Type-Options", "nosniff")
            add("Referrer-Policy", "no-referrer")
            add("Content-Security-Policy", "default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
        }
        x.sendResponseHeaders(codigo, b.size.toLong())
        x.responseBody.use { it.write(b) }
    }

    private fun corpo(x: HttpExchange): JsonObject {
        val b = x.requestBody.readNBytes(MAX_CORPO + 1)
        if (b.size > MAX_CORPO) throw Recusa(413, fala("Pedido grande demais"))
        if (b.isEmpty()) return JsonObject(emptyMap())
        return runCatching { Json.parseToJsonElement(b.decodeToString()).jsonObject }.getOrElse { throw Recusa(400, fala("Pedido mal escrito")) }
    }

    private fun perguntas(x: HttpExchange): Map<String, String> = x.requestURI.rawQuery.orEmpty().split('&').filter { '=' in it }
        .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }

    private fun biscoito(x: HttpExchange): String? = x.requestHeaders["Cookie"].orEmpty().flatMap { it.split(';') }
        .map { it.trim() }.firstOrNull { it.startsWith("xj=") }?.removePrefix("xj=")

    // endregion

    companion object {
        private const val MAX_CORPO = 100_000

        /** Números de código, que na tela não dizem nada. Continuam gravados e ao alcance do Claude. */
        private val SO_PARA_MAQUINA = setOf("code", "bitmask", "raw")

        private val PRIMEIROS = listOf(
            PidCatalog.ID_RPM, PidCatalog.ID_SPEED, PidCatalog.ID_COOLANT, PidCatalog.ADAPTER_VOLTAGE_ID,
        )

        private fun ordem(id: Int): Int = PRIMEIROS.indexOf(id).let { if (it >= 0) it else 1_000 + id }

        private fun casas(id: Int) = if (id == PidCatalog.ID_RPM) 0 else SignalStyle.decimals(id)

        private fun local(t: Long, forma: String) =
            Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(forma, Texts.locale))

        /** Uma linha por segundo, no mesmo formato do arquivo que o app gera. */
        fun texto(inicio: Long, fimMs: Int, series: Map<Int, List<Point>>): String = buildString {
            val ids = series.filterValues { it.isNotEmpty() }.keys.sorted()
            append(Csv.row(listOf(fala("hora"), fala("segundo")) + ids.map { id ->
                SignalStyle.label(id) + SignalStyle.unit(id).let { if (it.isEmpty()) "" else " ($it)" }
            }))
            for (segundo in 0..fimMs / 1_000) {
                val t = segundo * 1_000
                append(Csv.row(listOf(local(inicio + t, "HH:mm:ss"), segundo.toString()) + ids.map { id ->
                    Csv.number(TelemetryQueries.valueAt(series.getValue(id), t)?.let { SignalStyle.shown(id, it) }, casas(id))
                }))
            }
        }

        private fun sorteia(): String = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

        private fun iguais(a: String?, b: String) = a != null && MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
    }
}

internal object ObdNumero {
    fun arredonda(v: Double, casas: Int): Double {
        val f = Math.pow(10.0, casas.toDouble())
        return Math.round(v * f) / f
    }
}

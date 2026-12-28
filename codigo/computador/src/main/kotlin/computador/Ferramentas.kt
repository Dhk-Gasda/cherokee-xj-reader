package computador

import com.example.agenticcar.data.BoardMode
import com.example.agenticcar.data.ObdConnectionState
import com.example.agenticcar.protocol.ccd.CcdDecoder
import com.example.agenticcar.protocol.mcp.ObdMcpTools
import io.modelcontextprotocol.kotlin.sdk.server.ClientConnection
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.McpJson
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.lang.reflect.Proxy

/** O que o Claude pode perguntar. São as leituras do app mais duas próprias do computador; nenhuma envia nada ao carro. */
class Ferramentas(private val servidor: Server, private val programa: Programa) {

    init {
        // O diário e o GPS ficam no celular: aqui responderiam sempre vazio.
        SO_NO_CELULAR.forEach(servidor::removeTool)
        servidor.addTool(
            name = "get_board_status",
            description = "The reader board and this program: connection, whether the car is answering, the position of the board's physical " +
                "GRAVAR (write) switch, and trips being copied from the board's memory. Call it when live data is missing.",
        ) { _ -> texto(placa()) }
        servidor.addTool(
            name = "get_raw_bus",
            description = "Last raw recording of the car's CCD network, to work out what each message means. Without id: one row per message id " +
                "with count, usual interval, lowest and highest value of each byte and examples. With id: the latest messages of that id with their time.",
            inputSchema = ToolSchema(
                properties = buildJsonObject {
                    putJsonObject("id") { put("type", "string"); put("description", "Message id in hex, e.g. \"E4\".") }
                    putJsonObject("limit") { put("type", "number"); put("description", "With id: how many messages, 1-300 (default 60).") }
                },
            ),
        ) { pedido ->
            val a = pedido.arguments
            val id = (a?.get("id") as? JsonPrimitive)?.contentOrNull?.trim()?.uppercase()?.removePrefix("0X")
            texto(rede(id, (a?.get("limit") as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toInt() ?: 60))
        }
    }

    private fun texto(j: JsonObject) = CallToolResult(content = listOf(TextContent(j.toString())))

    private fun placa(): JsonObject = buildJsonObject {
        val c = programa.conexao
        val obd = programa.estado.obd.value
        put("program_version", Programa.versao)
        when (val f = c.fase) {
            Conexao.Fase.Parada -> put("board", "disconnected by the user")
            Conexao.Fase.Procurando -> put("board", "not found on any USB port")
            Conexao.Fase.CelularAssumiu -> put("board", "the phone took over the board")
            is Conexao.Fase.EmUso -> {
                put("board", "in use on ${f.onde}")
                put("simulated", f.simulada)
            }
        }
        put("car_answering", obd is ObdConnectionState.Connected)
        (obd as? ObdConnectionState.Error)?.let { put("last_error", it.message) }
        put(
            "write_switch",
            when (programa.estado.boardMode.value) {
                BoardMode.WRITING_ENABLED -> "on (this version still only reads)"
                BoardMode.READ_ONLY -> "off, read only"
                else -> "unknown"
            },
        )
        put("copying_trips_from_board", c.trazendo)
        put("trips_copied_since_start", c.viagensTrazidas)
        put("raw_bus_recording", programa.bruto.latest()?.name)
    }

    private class Linha(val hora: String, val ms: Long, val certa: Boolean, val bytes: List<Int>) {
        val hex get() = bytes.joinToString(" ") { "%02X".format(it) }
    }

    private fun linhas(arquivo: File): Sequence<Linha> = arquivo.bufferedReader().lineSequence().drop(1).mapNotNull { l ->
        val c = l.split(';')
        val bytes = c.getOrNull(3)?.split(' ')?.mapNotNull { it.toIntOrNull(16) }
        if (bytes.isNullOrEmpty()) null else Linha(c[0], c[1].toLongOrNull() ?: 0, c[2] == "sim" || c[2] == "yes", bytes)
    }

    private fun rede(id: String?, limite: Int): JsonObject {
        val arquivo = programa.bruto.latest() ?: return buildJsonObject { put("error", "Nothing recorded yet. Connect the board with the ignition on.") }
        val numero = id?.toIntOrNull(16)
        if (id != null && numero == null) return buildJsonObject { put("error", "id must be hex, e.g. E4") }
        val nota = "The last byte of each message is the sum. Meanings are not confirmed on this car."
        if (numero != null) {
            val ultimas = ArrayDeque<Linha>()
            linhas(arquivo).filter { it.bytes[0] == numero }.forEach { ultimas += it; if (ultimas.size > limite.coerceIn(1, 300)) ultimas.removeFirst() }
            return buildJsonObject {
                put("file", arquivo.name)
                put("note", nota)
                putJsonArray("messages") { ultimas.forEach { add("${it.hora} ${it.hex}" + if (it.certa) "" else " (bad sum)") } }
            }
        }
        class Resumo {
            var n = 0; var erradas = 0; var antes = -1L
            val passos = ArrayList<Long>(); val minimo = ArrayList<Int>(); val maximo = ArrayList<Int>(); val exemplos = LinkedHashSet<String>()
        }
        val porId = sortedMapOf<Int, Resumo>()
        linhas(arquivo).forEach { l ->
            val r = porId.getOrPut(l.bytes[0]) { Resumo() }
            r.n++
            if (!l.certa) { r.erradas++; return@forEach }
            if (r.antes >= 0 && r.passos.size < 2_000) r.passos += l.ms - r.antes
            r.antes = l.ms
            l.bytes.drop(1).dropLast(1).forEachIndexed { i, b ->
                if (i >= r.minimo.size) { r.minimo += b; r.maximo += b }
                r.minimo[i] = minOf(r.minimo[i], b); r.maximo[i] = maxOf(r.maximo[i], b)
            }
            if (r.exemplos.size < 4) r.exemplos += l.hex
        }
        return buildJsonObject {
            put("file", arquivo.name)
            put("note", nota)
            putJsonArray("ids") {
                // Ruído inventa IDs que aparecem uma vez só, com a soma errada.
                porId.filterValues { it.n > it.erradas }.forEach { (n, r) ->
                    addJsonObject {
                        put("id", "%02X".format(n))
                        put("known", n in CcdDecoder.ids)
                        put("count", r.n)
                        put("bad_sums", r.erradas)
                        put("usual_interval_ms", r.passos.sorted().getOrNull(r.passos.size / 2))
                        putJsonArray("byte_min") { r.minimo.forEach { add(it) } }
                        putJsonArray("byte_max") { r.maximo.forEach { add(it) } }
                        putJsonArray("examples") { r.exemplos.forEach { add(it) } }
                    }
                }
            }
            put("only_bad_sums", porId.values.filter { it.n == it.erradas }.sumOf { it.n })
        }
    }

    /** O que a ponte precisa saber para se apresentar ao Claude mesmo com o programa fechado. */
    fun catalogo(): JsonObject = buildJsonObject {
        put("versao", Programa.versao)
        put("instrucoes", INSTRUCOES)
        putJsonArray("ferramentas") {
            servidor.tools.values.forEach { registrada ->
                val t = McpJson.encodeToJsonElement(registrada.tool) as JsonObject
                add(JsonObject(t.filterKeys { it in setOf("name", "description", "inputSchema") } + ("annotations" to buildJsonObject {
                    put("readOnlyHint", true)
                    put("openWorldHint", false)
                })))
            }
        }
    }

    val nomes: Set<String> get() = servidor.tools.keys

    suspend fun chama(nome: String, argumentos: JsonObject?): JsonElement {
        val f = servidor.tools[nome]
        val r = if (f == null) CallToolResult(content = listOf(TextContent(fala("Esta versão do programa não tem a leitura {0}.", nome))), isError = true)
        else f.handler(SEM_CLIENTE, CallToolRequest(CallToolRequestParams(name = nome, arguments = argumentos)))
        // A resposta vem duas vezes, em texto e em estrutura; ao Claude basta uma.
        return JsonObject((McpJson.encodeToJsonElement(r) as JsonObject).filterKeys { it == "content" || it == "isError" })
    }

    companion object {
        val SO_NO_CELULAR = listOf("get_diary", "get_route", "get_storage_stats")

        val INSTRUCOES = """
            |This is the Windows program for the owner's own reader board, connected by USB. It has its own trips: the ones watched live here and the ones the
            |board recorded alone. Trips recorded by the phone app, the maintenance diary and GPS stay on the phone: there is no get_diary or get_route here, whatever is said below. It is not possible to clear codes, move parts
            |or write to any module from here, and never tell the owner otherwise. If live data is missing, call get_board_status. To identify an unknown
            |message of the car's network, use get_raw_bus and compare it with what the owner says was done and when.
        """.trimMargin() + "\n\n" + // A ponte é montada uma vez para os dois idiomas: quem escolhe o da resposta é a pergunta.
            ObdMcpTools.instructions().replace(Regex("Answer in\\s+(Portuguese|English)"), "Answer in the language the owner writes in")

        /** As ferramentas só leem e não falam com o cliente; quem fala com ele é a ponte. */
        private val SEM_CLIENTE = Proxy.newProxyInstance(ClientConnection::class.java.classLoader, arrayOf(ClientConnection::class.java)) { _, m, _ ->
            if (m.name == "getSessionId") "computador" else throw UnsupportedOperationException(m.name)
        } as ClientConnection
    }
}

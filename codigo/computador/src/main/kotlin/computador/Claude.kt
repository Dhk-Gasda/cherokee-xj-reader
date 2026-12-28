package computador

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File

/** Onde estão a extensão e a ponte, para a tela ensinar a ligar o Claude. */
object Claude {
    /** O lançador diz em que pasta o programa está; rodando pelo código-fonte não há nenhuma. */
    private val instalado: File? = System.getProperty("cherokee.pasta")?.let(::File)

    fun situacao(): JsonObject = buildJsonObject {
        val extensao = instalado?.let { File(it, "claude/cherokee-xj.mcpb") }?.takeIf { it.exists() }
        val ponte = instalado?.let { File(it, "claude/ponte-cherokee.exe") }?.takeIf { it.exists() }
        put("extensao", extensao?.path)
        put("ponte", ponte?.path)
        put("manual", ponte?.let {
            buildJsonObject {
                putJsonObject("mcpServers") {
                    putJsonObject("cherokee-xj") {
                        put("command", JsonPrimitive(it.path))
                        putJsonArray("args") {}
                    }
                }
            }.toString()
        })
    }
}

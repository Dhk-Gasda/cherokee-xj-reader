package computador

import android.util.Log
import java.io.File
import java.io.IOException

/** Mostra a tela em uma janela própria do Edge ou do Chrome; sem eles, no navegador padrão. */
object Janela {
    fun abre(endereco: String) {
        val tentativas = if (System.getProperty("os.name").startsWith("Windows")) {
            val raizes = listOf("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA").mapNotNull(System::getenv)
            listOf("Microsoft/Edge/Application/msedge.exe", "Google/Chrome/Application/chrome.exe")
                .flatMap { r -> raizes.map { File(it, r) } }.filter { it.exists() }
                .map { listOf(it.path, "--app=$endereco", "--window-size=1180,860") } +
                listOf(listOf("rundll32", "url.dll,FileProtocolHandler", endereco))
        } else {
            listOf(listOf("xdg-open", endereco))
        }
        for (comando in tentativas) {
            try {
                ProcessBuilder(comando).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                return
            } catch (e: IOException) {
                Log.w("Janela", "não abriu com ${comando.first()}: ${e.message}")
            }
        }
    }
}

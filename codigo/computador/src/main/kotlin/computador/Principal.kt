package computador

import android.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

private const val USO = """Cherokee XJ no computador
  --pasta CAMINHO        onde ficam as viagens (padrão: pasta CherokeeXJ do usuário)
  --sem-janela           não abre a tela, só escreve o endereço
  --conecta ONDE         já começa em uma porta (COM5) ou simulação (SIMULADA:PLACA)
  --catalogo ARQUIVO     escreve o que o Claude pode perguntar e sai (usado ao montar a ponte)"""

fun main(args: Array<String>) {
    fun opcao(nome: String) = args.indexOf(nome).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    if ("--ajuda" in args) return println(USO)

    val catalogo = opcao("--catalogo")
    if (catalogo != null) {
        val p = Programa(Files.createTempDirectory("cherokee").toFile())
        File(catalogo).writeText(p.ferramentas.catalogo().toString())
        exitProcess(0)
    }

    // Fora de AppData de propósito: para o Claude instalado pela loja do Windows, AppData pode ser outra pasta.
    val pasta = File(opcao("--pasta") ?: "${System.getProperty("user.home")}/CherokeeXJ").apply { mkdirs() }
    val recado = File(pasta, "ponte.json")
    val trava = trava(pasta)
    if (trava == null) {
        if (!chamaAberto(recado)) System.err.println("O programa já está aberto, mas não respondeu.")
        return
    }
    Log.iniciaEm(pasta)
    Log.i("Principal", "Cherokee XJ ${Programa.versao}, Java ${System.getProperty("java.version")}, ${System.getProperty("os.name")}")
    Thread.setDefaultUncaughtExceptionHandler { t, e -> Log.e("Principal", "Erro em ${t.name}", e) }

    val fim = CountDownLatch(1)
    val programa = Programa(pasta)
    lateinit var pagina: Pagina
    pagina = Pagina(programa, aoEncerrar = { fim.countDown() }, aoAbrir = { Janela.abre(pagina.endereco) })
    pagina.inicia()
    escreve(recado, buildJsonObject { put("porta", pagina.numeroDaPorta); put("chave", pagina.chaveDaPonte) }.toString())
    programa.conexao.conecta(opcao("--conecta"))
    if ("--sem-janela" in args) println(pagina.endereco) else Janela.abre(pagina.endereco)

    val salvo = CountDownLatch(1)
    Runtime.getRuntime().addShutdownHook(Thread {
        // O Windows desligando também passa por aqui: segura até a viagem estar no disco.
        fim.countDown()
        salvo.await(6, TimeUnit.SECONDS)
    })
    while (!fim.await(5, TimeUnit.SECONDS)) if (pagina.sobrando()) break
    Log.i("Principal", "encerrando")
    Thread.sleep(300)  // a resposta do botão Encerrar ainda está saindo
    pagina.para()
    programa.encerra()
    recado.delete()
    trava.release()
    salvo.countDown()
    // Em uma parada pedida pelo sistema, `exit` já está em curso e chamá-lo de novo travaria.
    Runtime.getRuntime().halt(0)
}

private fun trava(pasta: File): FileLock? = try {
    RandomAccessFile(File(pasta, "aberto"), "rw").channel.tryLock()
} catch (e: java.io.IOException) {
    null
}

private fun escreve(arquivo: File, texto: String) {
    val novo = File(arquivo.path + ".novo")
    novo.writeText(texto)
    runCatching { novo.setReadable(false, false); novo.setReadable(true, true) }
    Files.move(novo.toPath(), arquivo.toPath(), StandardCopyOption.REPLACE_EXISTING)
}

/** O programa já estava aberto: pede a ele que mostre a tela. */
private fun chamaAberto(recado: File): Boolean = runCatching {
    val r = Json.parseToJsonElement(recado.readText()).jsonObject
    val c = URI("http://127.0.0.1:${r.getValue("porta").jsonPrimitive.content}/ponte/abrir").toURL()
        .openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
    c.requestMethod = "POST"
    c.connectTimeout = 3_000
    c.readTimeout = 3_000
    c.setRequestProperty("Authorization", "Bearer " + r.getValue("chave").jsonPrimitive.content)
    c.responseCode == 200
}.getOrDefault(false)

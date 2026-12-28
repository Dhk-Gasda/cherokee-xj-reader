// O pouco do Android que o código do app usa, feito para o computador.
package android.content

import java.io.File

/** Uma pasta do computador no lugar do espaço reservado que o Android dá a cada app. */
class Context(val filesDir: File) {
    private val prefs = HashMap<String, SharedPreferences>()

    val cacheDir: File get() = File(filesDir, "temporario")

    fun getDatabasePath(name: String) = File(filesDir, name)

    /** Uma só cópia de cada arquivo: duas se apagariam uma à outra. */
    @Synchronized
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        prefs.getOrPut(name) { SharedPreferences(File(filesDir, "ajustes/$name.properties")) }

    companion object {
        const val MODE_PRIVATE = 0
    }
}

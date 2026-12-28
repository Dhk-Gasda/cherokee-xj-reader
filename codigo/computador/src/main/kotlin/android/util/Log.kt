package android.util

import java.io.File
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Escreve em `registro.txt`. Guarda a execução atual e a anterior. */
object Log {
    private const val MAX_BYTES = 2_000_000L
    private var file: File? = null

    @Synchronized
    fun iniciaEm(dir: File) {
        val f = File(dir, "registro.txt")
        val before = File(dir, "registro-anterior.txt")
        if (f.exists()) {
            before.delete()
            f.renameTo(before)
        }
        file = f
    }

    fun i(tag: String, text: String) = write("I", tag, text, null)
    fun w(tag: String, text: String, e: Throwable? = null) = write("A", tag, text, e)
    fun e(tag: String, text: String, e: Throwable? = null) = write("E", tag, text, e)

    @Synchronized
    private fun write(level: String, tag: String, text: String, e: Throwable?): Int {
        val line = "${LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS)} $level $tag: $text\n" + (e?.stackTraceToString().orEmpty())
        val f = file
        if (f == null) System.err.print(line)
        else if (f.length() < MAX_BYTES) runCatching { f.appendText(line) }
        return 0
    }
}

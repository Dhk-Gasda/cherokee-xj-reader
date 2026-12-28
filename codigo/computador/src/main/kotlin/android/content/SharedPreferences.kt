package android.content

import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/** Ajustes em um arquivo de texto. Cada gravação troca o arquivo inteiro, para uma queda de energia não deixá-lo pela metade. */
class SharedPreferences(private val file: File) {
    private val values = Properties().apply {
        if (file.exists()) {
            try {
                file.reader().use(::load)
            } catch (e: Exception) {
                Log.e("Ajustes", "Não li ${file.name}", e)
            }
        }
    }

    @Synchronized private fun get(key: String): String? = values.getProperty(key)

    fun contains(key: String) = get(key) != null
    fun getString(key: String, default: String?): String? = get(key) ?: default
    fun getInt(key: String, default: Int) = get(key)?.toIntOrNull() ?: default
    fun getLong(key: String, default: Long) = get(key)?.toLongOrNull() ?: default
    fun getFloat(key: String, default: Float) = get(key)?.toFloatOrNull() ?: default
    fun getBoolean(key: String, default: Boolean) = get(key)?.toBooleanStrictOrNull() ?: default

    fun edit() = Editor()

    inner class Editor {
        private var clear = false
        private val changes = LinkedHashMap<String, String?>()

        private fun set(key: String, value: String?) = apply { changes[key] = value }
        fun putString(key: String, value: String?) = set(key, value)
        fun putInt(key: String, value: Int) = set(key, value.toString())
        fun putLong(key: String, value: Long) = set(key, value.toString())
        fun putFloat(key: String, value: Float) = set(key, value.toString())
        fun putBoolean(key: String, value: Boolean) = set(key, value.toString())
        fun remove(key: String) = set(key, null)
        fun clear() = apply { clear = true }

        fun apply(): Unit = synchronized(this@SharedPreferences) {
            if (clear) values.clear()
            changes.forEach { (k, v) -> if (v == null) values.remove(k) else values.setProperty(k, v) }
            try {
                file.parentFile.mkdirs()
                val fresh = File(file.path + ".novo")
                fresh.writer().use { values.store(it, null) }
                Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (e: IOException) {
                Log.e("Ajustes", "Não gravei ${file.name}", e)
            }
        }
    }
}

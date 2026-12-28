package com.example.agenticcar.service.board

import com.example.agenticcar.text.tr
import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.Writer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

fun interface RawBusSink {
    /** One message of the CCD network, id and sum included. [options] is not 0 when the sum is wrong. */
    fun onMessage(boardMs: Long, options: Int, message: IntArray)
}

/**
 * The messages of the car's network exactly as the board heard them, one CSV file per connection. What the
 * XJ 98 really sends is still unknown, and only the raw bytes can confirm or correct the conversions.
 */
@Singleton
class RawBusLog(private val dir: File, private val maxBytes: Long, private val now: () -> Long) {

    @Inject constructor(@ApplicationContext context: Context) : this(File(context.filesDir, "rede"), MAX_BYTES, System::currentTimeMillis)

    /** The newest file with something in it. */
    fun latest(): File? = files().lastOrNull { it.length() > HEADER.length }

    private fun files() = dir.listFiles { f -> f.name.endsWith(".csv") }.orEmpty().sortedBy { it.name }

    fun open(simulated: Boolean): Session {
        dir.mkdirs()
        files().dropLast(KEEP - 1).forEach { it.delete() }
        val name = "rede_${format(now(), "yyyy-MM-dd_HHmmss")}${if (simulated) "_simulada" else ""}.csv"
        return Session(File(dir, name))
    }

    /** Never throws: a full phone must not cost the connection, nor the alarms that depend on it. */
    inner class Session(private val file: File) : RawBusSink, Closeable {
        private var out: Writer? = null
        private var written = 0L
        private var flushedAt = 0L
        private var closed = false

        @Synchronized
        override fun onMessage(boardMs: Long, options: Int, message: IntArray) {
            if (closed || written >= maxBytes) return
            val t = now()
            val line = buildString {
                append(format(t, "HH:mm:ss.SSS")).append(';').append(boardMs).append(';')
                append(if (options and 1 == 0) tr("sim") else tr("não")).append(';')
                message.joinTo(this, " ") { "%02X".format(it) }
                append('\n')
            }
            try {
                // The file is only created when there is something to keep.
                val w = out ?: file.bufferedWriter().also { it.write(HEADER); out = it; flushedAt = t }
                w.write(line)
                written += line.length
                if (t - flushedAt >= FLUSH_MS) {
                    w.flush()
                    flushedAt = t
                }
            } catch (e: IOException) {
                Log.w("RawBusLog", "Raw log stopped", e)
                close()
            }
        }

        @Synchronized
        override fun close() {
            closed = true
            try {
                out?.close()
            } catch (e: IOException) {
                Log.w("RawBusLog", "Raw log not closed", e)
            }
            out = null
        }
    }

    private fun format(t: Long, pattern: String): String =
        Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern, Locale.ROOT))

    private companion object {
        const val HEADER = "hora;ms da placa;soma certa;mensagem\n"
        const val KEEP = 5
        const val FLUSH_MS = 2_000L

        /** More than an hour of a busy network. */
        const val MAX_BYTES = 20_000_000L
    }
}

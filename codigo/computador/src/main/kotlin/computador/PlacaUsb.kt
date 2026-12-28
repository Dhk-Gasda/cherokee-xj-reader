package computador

import android.util.Log
import com.example.agenticcar.protocol.board.BoardCodec
import com.example.agenticcar.service.board.BoardTransport
import com.fazecast.jSerialComm.SerialPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Uma porta serial do computador. [placa]: tem o número de fabricante e de produto da USB do ESP32-S3. */
data class Porta(val nome: String, val descricao: String, val placa: Boolean)

/** A placa pela USB-C: a mesma conversa do Bluetooth, em uma porta serial comum. */
class PlacaUsb : BoardTransport {
    private val chegada = Channel<ByteArray>(Channel.UNLIMITED)
    override val incoming get() = chegada

    private val fechada = AtomicBoolean(false)
    private val escopo = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val escrita = Any()

    @Volatile private var porta: SerialPort? = null

    override val isConnected: Boolean get() = !fechada.get() && porta != null

    override suspend fun connect(address: String): String = withContext(Dispatchers.IO) {
        val p = try {
            SerialPort.getCommPort(address)
        } catch (e: RuntimeException) {
            throw IOException(fala("Não achei a porta {0}", address), e)
        }
        p.setBaudRate(115_200)
        p.setComPortTimeouts(SerialPort.TIMEOUT_NONBLOCKING or SerialPort.TIMEOUT_WRITE_BLOCKING, 0, WRITE_MS)
        // Na USB do ESP32-S3 estes dois sinais reiniciam a placa ou a põem em modo de gravação: ficam desligados desde antes de abrir.
        p.clearDTR()
        p.clearRTS()
        if (!p.openPort(0)) {
            throw IOException(fala("Não consegui abrir a porta {0}. Feche outro programa que esteja usando a placa e tente de novo.", address))
        }
        porta = p
        if (fechada.get()) {
            p.closePort()
            throw IOException(fala("Ligação cancelada"))
        }
        thread(isDaemon = true, name = "placa-usb") { escuta(p) }
        escopo.launch { avisaPresenca() }
        fala("Placa na {0}", address)
    }

    private fun escuta(p: SerialPort) {
        val b = ByteArray(4096)
        var falhas = 0
        while (!fechada.get()) {
            val esperando = p.bytesAvailable()
            val n = if (esperando > 0) p.readBytes(b, minOf(esperando, b.size)) else esperando
            if (n > 0) chegada.trySend(b.copyOf(n)) else Thread.sleep(PAUSE_MS)
            // Um erro solto acontece com a porta boa; com o cabo tirado, todos falham.
            falhas = if (n < 0) falhas + 1 else 0
            if (falhas == MAX_FALHAS) {
                Log.i("PlacaUsb", "a porta sumiu (erro ${p.lastErrorCode})")
                break
            }
        }
        close()
    }

    /** A placa solta a conversa depois de 30 s sem pedido, pois o cabo ligado não diz se o programa continua aberto. */
    private suspend fun avisaPresenca() {
        while (true) {
            delay(PRESENCE_MS)
            try {
                manda(BoardCodec.encode(STATUS, 0))
            } catch (e: IOException) {
                return
            }
        }
    }

    override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) { manda(bytes) }

    private fun manda(bytes: ByteArray) = synchronized(escrita) {
        val p = porta
        if (fechada.get() || p == null) throw IOException(fala("Placa desconectada"))
        if (p.writeBytes(bytes, bytes.size) != bytes.size) {
            close()
            throw IOException(fala("A placa parou de receber"))
        }
    }

    override fun close() {
        if (!fechada.compareAndSet(false, true)) return
        escopo.cancel()
        chegada.close()
        // Fechar pode esperar a leitura em andamento terminar; quem pediu não precisa esperar junto.
        porta?.let { p -> thread(isDaemon = true) { p.closePort() } }
    }

    companion object {
        private const val STATUS = 0x02
        private const val PAUSE_MS = 5L
        private const val MAX_FALHAS = 60
        private const val WRITE_MS = 1_000
        private const val PRESENCE_MS = 10_000L

        private const val ESPRESSIF = 0x303A
        private const val USB_DO_CHIP = 0x1001

        fun portas(): List<Porta> = try {
            SerialPort.getCommPorts().map {
                Porta(it.systemPortName, it.descriptivePortName, it.vendorID == ESPRESSIF && it.productID == USB_DO_CHIP)
            }
        } catch (e: Throwable) {
            Log.e("PlacaUsb", "Não consegui listar as portas", e)
            emptyList()
        }
    }
}

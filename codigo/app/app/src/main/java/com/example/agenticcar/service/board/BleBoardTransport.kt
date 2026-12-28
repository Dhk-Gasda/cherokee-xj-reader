package com.example.agenticcar.service.board

import com.example.agenticcar.text.tr
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import com.example.agenticcar.service.ObdBluetoothManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID

/**
 * Bluetooth LE link to our own board, already paired in the phone's settings with the password on its label.
 * One instance per connection attempt.
 *
 * Android allows one GATT operation at a time and reports its end in a callback, so each step waits for its
 * own [Step] before the next begins. Written from the protocol document; never run against a real board.
 */
@SuppressLint("MissingPermission") // checked in connect()
class BleBoardTransport(
    private val context: Context,
    private val adapter: BluetoothAdapter,
) : BoardTransport {

    private enum class Step { CONNECT, MTU, SERVICES, SUBSCRIBE, WRITE }

    private class Waiting(val step: Step, val done: CompletableDeferred<Unit> = CompletableDeferred())

    private val pieces = Channel<ByteArray>(Channel.UNLIMITED)
    override val incoming get() = pieces

    private val operations = Mutex()
    @Volatile private var waiting: Waiting? = null
    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var linked = false
    @Volatile private var mtu = MIN_MTU
    private var outbox: BluetoothGattCharacteristic? = null

    override val isConnected: Boolean get() = linked

    override suspend fun connect(address: String): String {
        check(ObdBluetoothManager.hasConnectPermission(context)) { tr("Falta a permissão de Bluetooth") }
        val device = adapter.getRemoteDevice(address)
        if (device.bondState != BluetoothDevice.BOND_BONDED) {
            throw IOException(tr("Este celular não está pareado com a placa. Toque no botão BOOT dela. Quando a luz azul piscar, pareie em até 2 minutos nos ajustes de Bluetooth, com a senha da etiqueta."))
        }
        try {
            run(Step.CONNECT, CONNECT_TIMEOUT_MS) {
                gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
                gatt != null
            }
        } catch (e: IOException) {
            // Asleep, it does not show up on Bluetooth at all.
            throw IOException(tr(NOT_FOUND), e)
        }
        val g = gatt ?: throw IOException(tr(DROPPED))
        // Everything also works with the smallest packets, so a refusal here is not a failure.
        runCatchingIo { run(Step.MTU) { g.requestMtu(WANTED_MTU) } }
        run(Step.SERVICES) { g.discoverServices() }
        val service = g.getService(SERVICE) ?: throw IOException(tr("Este aparelho não é a placa XJ-Leitor"))
        val write = service.getCharacteristic(WRITE)
        val notify = service.getCharacteristic(NOTIFY)
        val switch = notify?.getDescriptor(CLIENT_CONFIG)
        if (write == null || switch == null) throw IOException(tr("A placa não tem a comunicação que este app conhece"))
        outbox = write
        g.setCharacteristicNotification(notify, true)
        run(Step.SUBSCRIBE) { subscribe(g, switch) }
        return device.name ?: address
    }

    override suspend fun write(bytes: ByteArray) {
        val g = gatt
        val target = outbox
        if (!linked || g == null || target == null) throw IOException(tr("Placa desconectada"))
        val room = mtu - ATT_OVERHEAD
        for (start in bytes.indices step room) {
            val piece = bytes.copyOfRange(start, (start + room).coerceAtMost(bytes.size))
            run(Step.WRITE) { send(g, target, piece) }
        }
    }

    override fun close() {
        linked = false
        val g = gatt
        gatt = null
        runCatching { g?.disconnect() }
        runCatching { g?.close() }
        waiting?.done?.completeExceptionally(IOException(tr(DROPPED)))
        pieces.close()
    }

    /** Starts one operation and waits for its callback. */
    private suspend fun run(step: Step, timeoutMs: Long = STEP_TIMEOUT_MS, start: () -> Boolean) = operations.withLock {
        val mine = Waiting(step)
        waiting = mine
        try {
            if (!start()) throw IOException(tr("O Bluetooth recusou a operação com a placa"))
            withTimeoutOrNull(timeoutMs) { mine.done.await() } ?: throw IOException(tr("A placa não respondeu a tempo"))
        } finally {
            waiting = null
        }
    }

    private inline fun runCatchingIo(block: () -> Unit) {
        try {
            block()
        } catch (e: IOException) {
            if (!linked) throw e
        }
    }

    private fun finished(step: Step, status: Int) {
        val w = waiting?.takeIf { it.step == step } ?: return
        if (status == BluetoothGatt.GATT_SUCCESS) {
            w.done.complete(Unit)
        } else {
            w.done.completeExceptionally(IOException(tr("Erro {0} do Bluetooth com a placa", status)))
        }
    }

    @Suppress("DEPRECATION") // the replacements exist only from Android 13 on
    private fun subscribe(g: BluetoothGatt, switch: BluetoothGattDescriptor): Boolean {
        val on = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return g.writeDescriptor(switch, on) == BluetoothStatusCodes.SUCCESS
        switch.value = on
        return g.writeDescriptor(switch)
    }

    @Suppress("DEPRECATION")
    private fun send(g: BluetoothGatt, target: BluetoothGattCharacteristic, piece: ByteArray): Boolean {
        val type = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return g.writeCharacteristic(target, piece, type) == BluetoothStatusCodes.SUCCESS
        target.writeType = type
        target.value = piece
        return g.writeCharacteristic(target)
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                linked = true
                finished(Step.CONNECT, status)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                linked = false
                waiting?.done?.completeExceptionally(IOException(tr(DROPPED)))
                pieces.close()
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = newMtu
            finished(Step.MTU, status)
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = finished(Step.SERVICES, status)

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = finished(Step.SUBSCRIBE, status)

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) = finished(Step.WRITE, status)

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            pieces.trySend(value)
        }

        // Android 12 and older call only this one; newer versions only the one above.
        @Deprecated("Android 12 and older")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            pieces.trySend(characteristic.value.copyOf())
        }
    }

    companion object {
        const val NAME_PREFIX = "XJ-Leitor"

        private val SERVICE = UUID.fromString("c81b0001-368e-454f-9400-b4b20e839ad1")
        private val WRITE = UUID.fromString("c81b0002-368e-454f-9400-b4b20e839ad1")
        private val NOTIFY = UUID.fromString("c81b0003-368e-454f-9400-b4b20e839ad1")
        private val CLIENT_CONFIG = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private const val MIN_MTU = 23
        private const val WANTED_MTU = 247
        private const val ATT_OVERHEAD = 3
        private const val CONNECT_TIMEOUT_MS = 15_000L
        private const val STEP_TIMEOUT_MS = 5_000L
        private const val NOT_FOUND = "Não encontrei a placa. Ela pode estar dormindo: ligue a ignição ou toque no botão BOOT dela. Se não adiantar, confira o encaixe na tomada OBD."
        private const val DROPPED = "A ligação com a placa caiu"

        /** The paired device at [address] is our board, by the name that it announces. */
        fun isBoard(context: Context, adapter: BluetoothAdapter, address: String): Boolean =
            ObdBluetoothManager.bondedDevices(context, adapter).any { it.address == address && it.name.startsWith(NAME_PREFIX) }
    }
}

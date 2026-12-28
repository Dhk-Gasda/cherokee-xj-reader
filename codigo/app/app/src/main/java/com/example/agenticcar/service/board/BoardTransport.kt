package com.example.agenticcar.service.board

import kotlinx.coroutines.channels.ReceiveChannel

/** Moves bytes to and from the board. Bluetooth LE today; USB would be another implementation. */
interface BoardTransport {
    val isConnected: Boolean

    /** Pieces of the stream, cut anywhere. Closed when the link drops. */
    val incoming: ReceiveChannel<ByteArray>

    /** Opens the link and returns the board's name. */
    suspend fun connect(address: String): String

    suspend fun write(bytes: ByteArray)

    /** Safe to call repeatedly from any thread. */
    fun close()
}

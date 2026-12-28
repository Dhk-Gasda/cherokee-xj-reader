package com.example.agenticcar.protocol.board

/**
 * What the app may ask of the board. This list is complete on purpose: the protocol also has CCD_SEND (12)
 * and a range kept for programming the car (60 to 6F), and none of them exists in the app.
 */
enum class BoardRequest(val type: Int) {
    HELLO(0x01),
    CCD_CONFIG(0x10),
    CCD_FILTER(0x11),
    /** Only with the readings of [com.example.agenticcar.protocol.sci.SciQuery]. */
    SCI_REQUEST(0x20),
    OBD_OPEN(0x30),
    OBD_REQUEST(0x31),
    OBD_CLOSE(0x32),
    /** What the board recorded with no phone around. Both only read the board's own memory. */
    TRIP_LIST(0x50),
    TRIP_PAGE(0x51),
    /** Replace the program of the board itself. Nothing of this reaches the car. */
    UPDATE_START(0x70),
    UPDATE_BLOCK(0x71),
    UPDATE_END(0x72),
    UPDATE_CANCEL(0x73),
}

object BoardNotice {
    const val HEARTBEAT = 0x40
    const val CCD_FRAME = 0x41
    const val FAULT = 0x42
}

/** First byte of every answer. */
object BoardResult {
    const val OK = 0
    const val CAR_SILENT = 1
    const val BUSY = 5
    const val LOW_VOLTAGE = 6
    const val INVALID = 7
    const val UNSUPPORTED = 8
    const val NOT_ALLOWED = 9
    const val OBD_NOT_OPEN = 10
    const val INTERNAL = 12
    const val ENGINE_ON = 13
}

enum class CcdState { OFF, SILENT, ALIVE, STUCK }

class BoardHello(val version: Int, val capabilities: Long, val firmware: String, val serial: String) {
    fun can(bit: Int) = capabilities shr bit and 1L == 1L

    /** Older programs always answer "off", which must not be taken for the position of the switch. */
    val tellsWriteSwitch: Boolean
        get() {
            val parts = firmware.split('.').map { it.toIntOrNull() ?: return false }
            if (parts.size != 3) return false
            return compareValuesBy(parts, WRITE_SWITCH_SINCE, { it[0] }, { it[1] }, { it[2] }) >= 0
        }

    companion object {
        const val CCD = 0
        const val SCI_ENGINE = 1
        const val OBD = 3
        const val BATTERY = 5
        const val TRIPS = 7
        const val UPDATE = 8
        private val WRITE_SWITCH_SINCE = listOf(0, 1, 2)

        /** [data] is the whole answer, starting with the result; null when it is too short. */
        fun parse(data: IntArray): BoardHello? {
            if (data.size < 7) return null
            val texts = String(CharArray(data.size - 7) { data[7 + it].toChar() }).split('\u0000')
            return BoardHello(data[1], data.number(3, 4), texts.getOrElse(0) { "" }, texts.getOrElse(1) { "" })
        }
    }
}

class Heartbeat(val boardMs: Long, val batteryV: Double, val ccdOn: Boolean, val obdOpen: Boolean, val writeSwitch: Boolean, val ccd: CcdState) {
    companion object {
        fun parse(data: IntArray): Heartbeat? {
            if (data.size < 24) return null
            return Heartbeat(
                boardMs = data.number(0, 4),
                batteryV = data.number(4, 2) / 1000.0,
                ccdOn = data[6] and 1 != 0,
                obdOpen = data[6] and 2 != 0,
                writeSwitch = data[6] and 4 != 0,
                ccd = CcdState.entries.getOrNull(data[7]) ?: return null,
            )
        }
    }
}

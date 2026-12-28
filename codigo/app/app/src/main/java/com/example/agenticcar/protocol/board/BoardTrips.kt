package com.example.agenticcar.protocol.board

/** A trip that the board recorded by itself. Times are tenths of a second on the board's own clock. */
data class StoredTrip(val number: Long, val epoch: Long, val start: Long, val end: Long, val firstPage: Long, val pages: Long)

/**
 * What the board has stored, some trips at a time. The board never knows the date: [epoch] names the run of its
 * clock, which starts again when it loses power, and [now] is that clock at the moment of the answer.
 */
class StoredTrips(val epoch: Long, val now: Long, val lastNumber: Long, val trips: List<StoredTrip>) {
    companion object {
        private const val HEAD = 13
        private const val ENTRY = 24

        /** [data] is the whole answer, starting with the result. */
        fun parse(data: IntArray): StoredTrips? {
            if (data.size < HEAD || (data.size - HEAD) % ENTRY != 0) return null
            val trips = (HEAD until data.size step ENTRY).map { at ->
                fun field(i: Int) = data.number(at + 4 * i, 4)
                StoredTrip(field(0), field(1), field(2), field(3), field(4), field(5))
            }
            return StoredTrips(data.number(1, 4), data.number(5, 4), data.number(9, 4), trips)
        }
    }
}

/** One page of the board's memory: messages of the car's network as they were heard, without their sums. */
class TripPage(val number: Long, val trip: Long, val epoch: Long, val time: Long, val batteryV: Double, val messages: List<Heard>) {
    /** [message] whole again, sum included. */
    class Heard(val time: Long, val message: IntArray)

    companion object {
        const val SIZE = 256
        private const val MARK = 0x56
        private const val RECORDS = 20
        private const val SUM = SIZE - 2

        /** Whole length of each message that the board records: the table of its own program, `tamanhoCcd`. */
        private val lengths: Map<Int, Int> =
            listOf(0x24, 0x42, 0x54, 0x84, 0x8C, 0x95, 0xA4, 0xAC, 0xB4, 0xCC, 0xD4, 0xE4, 0xEC).associateWith { 4 } +
                mapOf(0x25 to 3, 0xEE to 5, 0x0C to 6, 0xCE to 6)

        /** Null when the page is damaged: nothing of it can be trusted. */
        fun parse(page: IntArray): TripPage? {
            if (page.size != SIZE || page[0] != MARK || page[1] > SUM - RECORDS) return null
            if (BoardCodec.crc16(page, 0, SUM) != page.number(SUM, 2).toInt()) return null
            val time = page.number(10, 4)
            val messages = ArrayList<Heard>()
            var i = RECORDS
            val end = RECORDS + page[1]
            while (i + 2 <= end) {
                // A message with an unknown length hides where the next one starts.
                val size = (lengths[page[i + 1]] ?: break) - 2
                if (i + 2 + size > end) break
                val body = page.copyOfRange(i + 1, i + 2 + size)
                messages += Heard(time + page[i], body + (body.sum() and 0xFF))
                i += 2 + size
            }
            return TripPage(page.number(2, 4), page.number(6, 4), page.number(14, 4), time, page.number(18, 2) / 1000.0, messages)
        }
    }
}

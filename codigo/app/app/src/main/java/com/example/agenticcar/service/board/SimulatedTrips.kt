package com.example.agenticcar.service.board

import com.example.agenticcar.protocol.board.BoardCodec
import com.example.agenticcar.protocol.board.BoardResult
import com.example.agenticcar.protocol.board.TripPage
import com.example.agenticcar.protocol.board.number
import com.example.agenticcar.service.SimScenario
import com.example.agenticcar.service.SimulatedCherokeeLink

/** The board's own memory of trips, in the same pages that its program writes. Times in tenths of a second. */
class SimulatedTrips(var epoch: Long = 1, var now: Long = 0) {
    private class Trip(val number: Long, val epoch: Long, val start: Long, val firstPage: Int) {
        var end = start
        var pages = 0
    }

    private val trips = ArrayList<Trip>()
    val pages = ArrayList<IntArray>()

    /** [messages] with their sums, by the time they were heard. */
    fun record(messages: List<Pair<Long, IntArray>>, millivolts: Int = 14_100) {
        val trip = Trip(trips.size + 1L, epoch, messages.first().first, pages.size)
        var open: ArrayList<Int>? = null
        var openedAt = 0L
        fun close() {
            val body = open ?: return
            val page = le(pages.size.toLong()) + le(trip.number) + le(openedAt) + le(epoch) + listOf(millivolts and 0xFF, millivolts shr 8) + body
            val whole = (listOf(0x56, body.size) + page).let { it + List(TripPage.SIZE - 2 - it.size) { 0xFF } }.toIntArray()
            val sum = BoardCodec.crc16(whole, 0, whole.size)
            pages += whole + intArrayOf(sum and 0xFF, sum shr 8)
            trip.end = openedAt
            trip.pages++
            open = null
        }
        for ((time, message) in messages) {
            val body = message.dropLast(1)
            if (open?.let { it.size + 1 + body.size > ROOM || time - openedAt >= 250 } == true) close()
            val into = open ?: ArrayList<Int>().also { open = it; openedAt = time }
            into += (time - openedAt).toInt()
            into += body
        }
        close()
        trips += trip
        now = maxOf(now, messages.last().first)
    }

    fun forget() {
        trips.clear()
        pages.clear()
    }

    fun answer(type: Int, data: IntArray): List<Int> {
        val asked = data.number(0, 4)
        if (type == 0x51) {
            val page = pages.getOrNull(asked.toInt()) ?: return listOf(7)
            return listOf(BoardResult.OK) + page.toList()
        }
        val shown = trips.filter { it.number >= asked }.take(20)
        return listOf(BoardResult.OK) + le(epoch) + le(now) + le(trips.size.toLong()) +
            shown.flatMap { le(it.number) + le(it.epoch) + le(it.start) + le(it.end) + le(it.firstPage.toLong()) + le(it.pages.toLong()) }
    }

    private fun le(v: Long) = (0 until 4).map { (v shr (8 * it) and 0xFF).toInt() }

    companion object {
        private const val ROOM = TripPage.SIZE - 2 - 20

        /** Ten minutes of the simulated drive, over a quarter of an hour ago. */
        suspend fun sample(): SimulatedTrips {
            var ms = 0L
            val car = SimulatedCherokeeLink(SimScenario.BOARD, { ms })
            car.connect(SimScenario.BOARD.address)
            val heard = ArrayList<Pair<Long, IntArray>>()
            for (second in 9 until 600) {
                ms = second * 1_000L
                car.busMessages().filterIndexed { i, _ -> i < 2 || second % 5 == 0 }.forEach { heard += second * 10L to it }
            }
            return SimulatedTrips().apply {
                record(heard)
                now = 15_000
            }
        }
    }
}

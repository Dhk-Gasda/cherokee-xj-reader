package com.example.agenticcar.service

import com.example.agenticcar.protocol.board.StoredTrips
import com.example.agenticcar.protocol.board.TripPage

/** A link to a board that records trips by itself. */
interface TripSource {
    /** The board's serial number, or null when it does not record. */
    val recorderSerial: String?

    /** The oldest trips from number [from] on, as many as fit in one answer. */
    suspend fun storedTrips(from: Long): StoredTrips?

    /** Null when that page was lost, or gave way to a newer one. Throws when the board does not answer. */
    suspend fun tripPage(number: Long): TripPage?
}

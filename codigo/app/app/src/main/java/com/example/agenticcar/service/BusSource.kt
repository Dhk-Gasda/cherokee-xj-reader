package com.example.agenticcar.service

import com.example.agenticcar.data.recording.Reading
import kotlinx.coroutines.channels.ReceiveChannel

sealed interface BusEvent {
    class Readings(val readings: List<Reading>) : BusEvent

    /** These signals can no longer be trusted: whatever was last read must leave the screen. */
    class Lost(val signalIds: Set<Int>) : BusEvent
}

/** A link that also overhears the car's own network (CCD), without asking for anything. */
interface BusSource {
    /** The board answers and valid messages are going round the network right now. */
    val busAlive: Boolean
    val busEvents: ReceiveChannel<BusEvent>
}

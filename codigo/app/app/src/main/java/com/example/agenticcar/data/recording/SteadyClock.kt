package com.example.agenticcar.data.recording

/**
 * The phone's clock without its steps backwards. The network or the user may set it an hour back in the
 * middle of a drive; ages and durations computed across that step would be nonsense.
 */
class SteadyClock {
    private var last: Long? = null
    private var offset = 0L

    /** [t] as a time that never goes back. Small disorder between threads is levelled, not added up. */
    fun at(t: Long): Long {
        val before = last
        if (before != null && t + offset < before - DISORDER_MS) offset = before - t
        return maxOf(t + offset, before ?: Long.MIN_VALUE).also { last = it }
    }

    /** [t] on the same scale, without taking it as the present. */
    fun peek(t: Long): Long = t + offset

    fun reset() {
        last = null
        offset = 0
    }

    private companion object {
        const val DISORDER_MS = 5_000L
    }
}

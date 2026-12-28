package com.example.agenticcar.protocol.mcp

/**
 * Slows down whoever tries out access codes on the Wi-Fi. After [MAX_MISSES] wrong ones within [WINDOW_MS] an
 * address gets no answer for [BLOCK_MS], not even to the right code. Other addresses are not affected.
 */
class GuessLimiter(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {

    private class Record(val since: Long) {
        var misses = 0
        var blockedUntil: Long? = null
        fun over(now: Long) = blockedUntil?.let { now >= it } ?: (now - since >= WINDOW_MS)
    }

    private val records = HashMap<String, Record>()

    @Synchronized
    fun blocked(address: String): Boolean = records[address]?.let { it.blockedUntil != null && !it.over(clock()) } == true

    @Synchronized
    fun miss(address: String) {
        val now = clock()
        records.values.removeAll { it.over(now) }
        val record = records.getOrPut(address) { Record(now) }
        if (++record.misses >= MAX_MISSES) record.blockedUntil = now + BLOCK_MS
    }

    companion object {
        const val MAX_MISSES = 10
        const val WINDOW_MS = 60_000L
        const val BLOCK_MS = 60_000L
    }
}

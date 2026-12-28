package com.example.agenticcar.protocol

import com.example.agenticcar.protocol.mcp.GuessLimiter
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuessLimiterTest {
    private var now = 0L
    private val limiter = GuessLimiter { now }

    @Test
    fun blocksOnlyTheGuesserAndOnlyForAWhile() {
        repeat(GuessLimiter.MAX_MISSES - 1) { limiter.miss("a") }
        assertFalse(limiter.blocked("a"))
        limiter.miss("a")
        assertTrue(limiter.blocked("a"))
        assertFalse(limiter.blocked("b"))
        now += GuessLimiter.BLOCK_MS
        assertFalse(limiter.blocked("a"))
        limiter.miss("a")
        assertFalse("starts counting afresh", limiter.blocked("a"))
    }

    @Test
    fun aFewMistakesSpreadOut_neverBlock() {
        repeat(100) {
            limiter.miss("a")
            now += 10_000
            assertFalse(limiter.blocked("a"))
        }
    }
}

package io.github.odriew3j.meetp

import io.github.odriew3j.meetp.domain.util.ReconnectBackoff
import org.junit.Assert.assertEquals
import org.junit.Test

class ReconnectBackoffTest {

    @Test
    fun doublesAndCapsAtFifteenSeconds() {
        val backoff = ReconnectBackoff(initialDelayMs = 1_000L, maxDelayMs = 15_000L)
        assertEquals(1_000L, backoff.nextDelayMs())
        assertEquals(2_000L, backoff.nextDelayMs())
        assertEquals(4_000L, backoff.nextDelayMs())
        assertEquals(8_000L, backoff.nextDelayMs())
        assertEquals(15_000L, backoff.nextDelayMs())
        assertEquals(15_000L, backoff.nextDelayMs())
        assertEquals(6, backoff.currentAttempt)

        backoff.reset()
        assertEquals(0, backoff.currentAttempt)
        assertEquals(1_000L, backoff.nextDelayMs())
    }
}

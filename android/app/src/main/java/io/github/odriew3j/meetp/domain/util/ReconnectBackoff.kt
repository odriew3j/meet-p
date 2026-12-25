package io.github.odriew3j.meetp.domain.util

import kotlin.math.min

/**
 * Exponential backoff policy matching the Meet-P browser client:
 * 1s, 2s, 4s, 8s, capped at 15s between reconnect attempts.
 *
 * Keeps TCP reconnect storms off the signaling server during Wi-Fi flaps or server restarts.
 */
class ReconnectBackoff(
    private val initialDelayMs: Long = 1_000L,
    private val maxDelayMs: Long = 15_000L,
) {
    private var attempt: Int = 0

    /** Current 0-based retry counter. */
    val currentAttempt: Int get() = attempt

    /** Returns the next wait duration in milliseconds and increments the attempt counter. */
    fun nextDelayMs(): Long {
        val shift = min(attempt, 20)
        val factor = 1L shl shift
        val computed = if (factor > maxDelayMs / initialDelayMs) {
            maxDelayMs
        } else {
            min(initialDelayMs * factor, maxDelayMs)
        }
        attempt += 1
        return computed
    }

    /** Computes delay for a specific 0-based attempt without mutating state. */
    fun peekDelayMs(attemptIndex: Int): Long {
        val safe = attemptIndex.coerceIn(0, 20)
        val factor = 1L shl safe
        return if (factor > maxDelayMs / initialDelayMs) {
            maxDelayMs
        } else {
            min(initialDelayMs * factor, maxDelayMs)
        }
    }

    /** Resets backoff after a successful `joined` handshake. */
    fun reset() {
        attempt = 0
    }
}

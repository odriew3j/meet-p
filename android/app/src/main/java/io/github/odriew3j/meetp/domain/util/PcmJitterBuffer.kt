package io.github.odriew3j.meetp.domain.util

/**
 * Pure Kotlin ring/queue jitter buffer for 16 kHz mono signed 16-bit LE PCM audio.
 *
 * Network design trade-off:
 * - TCP guarantees in-order delivery, so packets arrive in bursts after a Wi-Fi stall.
 * - Pre-buffering [prebufferBytes] (default 100 ms) smooths small jitter before playback starts.
 * - Capping the buffer at [maxBacklogBytes] (default 500 ms) drops old audio instead of letting
 *   latency grow unbounded after head-of-line blocking.
 */
class PcmJitterBuffer(
    private val maxBacklogBytes: Int = DEFAULT_MAX_BACKLOG_BYTES,
    private val prebufferBytes: Int = DEFAULT_PREBUFFER_BYTES,
) {
    private val buffer = ArrayDeque<ByteArray>()
    private var totalBytes: Int = 0
    private var isPrimed: Boolean = false

    /** Total PCM bytes dropped to enforce the maximum latency cap. */
    var droppedBytes: Long = 0L
        private set

    val bufferedBytes: Int get() = totalBytes

    /**
     * Appends raw PCM bytes. Odd trailing bytes are ignored so 16-bit sample alignment
     * is never corrupted even if a sender delivers a malformed chunk.
     */
    fun push(chunk: ByteArray) {
        val alignedLen = chunk.size and 1.inv()
        if (alignedLen <= 0) return

        val aligned = if (alignedLen == chunk.size) chunk else chunk.copyOf(alignedLen)
        buffer.addLast(aligned)
        totalBytes += aligned.size

        // Enforce ~500 ms backlog ceiling by dropping oldest samples first.
        while (totalBytes > maxBacklogBytes && buffer.isNotEmpty()) {
            val overflow = totalBytes - maxBacklogBytes
            val head = buffer.removeFirst()
            if (head.size <= overflow) {
                totalBytes -= head.size
                droppedBytes += head.size
            } else {
                // Keep byte alignment even when trimming part of the head chunk.
                val trim = (overflow + 1) and 1.inv()
                val kept = if (trim >= head.size) {
                    totalBytes -= head.size
                    droppedBytes += head.size
                    null
                } else {
                    totalBytes -= trim
                    droppedBytes += trim
                    head.copyOfRange(trim, head.size)
                }
                if (kept != null && kept.isNotEmpty()) {
                    buffer.addFirst(kept)
                }
            }
        }

        if (!isPrimed && totalBytes >= prebufferBytes) {
            isPrimed = true
        }
    }

    /**
     * Pops up to [maxBytes] of contiguous aligned PCM audio once the jitter buffer is primed.
     * Returns `null` if waiting for prebuffer fill or currently empty (underrun resets priming).
     */
    fun poll(maxBytes: Int = DEFAULT_POLL_BYTES): ByteArray? {
        if (!isPrimed || totalBytes == 0) return null
        val target = (minOf(maxBytes, totalBytes)) and 1.inv()
        if (target <= 0) return null

        val out = ByteArray(target)
        var written = 0
        while (written < target && buffer.isNotEmpty()) {
            val head = buffer.removeFirst()
            val needed = target - written
            if (head.size <= needed) {
                head.copyInto(out, destinationOffset = written)
                written += head.size
            } else {
                head.copyInto(out, destinationOffset = written, startIndex = 0, endIndex = needed)
                buffer.addFirst(head.copyOfRange(needed, head.size))
                written += needed
            }
        }
        totalBytes -= written
        if (totalBytes == 0) {
            isPrimed = false
        }
        return out
    }

    /** Clears all queued audio and resets prebuffering (e.g. local mute or reconnect). */
    fun clear() {
        buffer.clear()
        totalBytes = 0
        isPrimed = false
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val BYTES_PER_SAMPLE = 2
        const val BYTES_PER_SECOND = SAMPLE_RATE_HZ * BYTES_PER_SAMPLE // 32_000 B/s
        const val DEFAULT_CHUNK_SAMPLES = 1_600 // 100 ms
        const val DEFAULT_CHUNK_BYTES = DEFAULT_CHUNK_SAMPLES * BYTES_PER_SAMPLE // 3_200 B
        const val DEFAULT_PREBUFFER_BYTES = DEFAULT_CHUNK_BYTES // 100 ms
        const val DEFAULT_MAX_BACKLOG_BYTES = BYTES_PER_SECOND / 2 // 500 ms = 16_000 B
        const val DEFAULT_POLL_BYTES = DEFAULT_CHUNK_BYTES
    }
}

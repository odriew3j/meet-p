package io.github.odriew3j.meetp

import io.github.odriew3j.meetp.domain.util.PcmJitterBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PcmJitterBufferTest {

    private fun sequentialBytes(count: Int, startValue: Int = 0): ByteArray =
        ByteArray(count) { i -> ((startValue + i) and 0xFF).toByte() }

    @Test
    fun holdsUntilPrebufferThresholdThenPlaysInOrder() {
        val buf = PcmJitterBuffer(maxBacklogBytes = 16_000, prebufferBytes = 3_200)

        buf.push(sequentialBytes(1_600, startValue = 0))
        assertNull("Should wait until prebuffer fills", buf.poll(1_600))

        buf.push(sequentialBytes(1_600, startValue = 1_600))
        val first = buf.poll(3_200)
        assertNotNull(first)
        assertEquals(3_200, first!!.size)
        assertEquals(0.toByte(), first[0])
        assertEquals(0, buf.bufferedBytes)

        // After underrun, priming resets.
        buf.push(sequentialBytes(800))
        assertNull(buf.poll(800))
    }

    @Test
    fun dropsOldestAudioWhenBacklogExceeds500Ms() {
        val buf = PcmJitterBuffer(maxBacklogBytes = 16_000, prebufferBytes = 3_200)

        // Simulate 3 browser frames of 4096 samples (8192 bytes each = 24,576 bytes > 16,000 cap).
        buf.push(ByteArray(8_192) { 1 })
        buf.push(ByteArray(8_192) { 2 })
        buf.push(ByteArray(8_192) { 3 })

        assertEquals(16_000, buf.bufferedBytes)
        assertEquals(8_576L, buf.droppedBytes)

        // Oldest chunk (all 1s) must have been dropped; remaining starts with 2s.
        val firstOut = buf.poll(4_000)
        assertNotNull(firstOut)
        assertEquals(2.toByte(), firstOut!![0])
    }

    @Test
    fun trimsOddTrailingBytesToPreserveSampleAlignment() {
        val buf = PcmJitterBuffer(maxBacklogBytes = 16_000, prebufferBytes = 4)
        buf.push(byteArrayOf(10, 11, 12, 13, 99)) // 5 bytes -> 4 aligned
        assertEquals(4, buf.bufferedBytes)
        assertArrayEquals(byteArrayOf(10, 11, 12, 13), buf.poll(10))
    }

    @Test
    fun clearDropsAllAudioAndResetsPriming() {
        val buf = PcmJitterBuffer(maxBacklogBytes = 16_000, prebufferBytes = 3_200)
        buf.push(ByteArray(4_000) { 7 })
        buf.clear()
        assertEquals(0, buf.bufferedBytes)
        assertNull(buf.poll(1_000))
        buf.push(ByteArray(1_600) { 5 })
        assertNull(buf.poll(1_600))
        assertTrue(buf.bufferedBytes == 1_600)
    }
}

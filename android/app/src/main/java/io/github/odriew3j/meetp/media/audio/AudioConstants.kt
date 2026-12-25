package io.github.odriew3j.meetp.media.audio

/**
 * Audio wire constants matching `meetp/server.py` and `web/index.html`.
 */
object AudioConstants {
    const val SAMPLE_RATE_HZ = 16_000
    const val CHUNK_SAMPLES = 1_600 // 100 ms => 10 binary frames/sec (limit is 60/s)
    const val BYTES_PER_SAMPLE = 2  // 16-bit signed PCM, little-endian, mono
    const val CHUNK_BYTES = CHUNK_SAMPLES * BYTES_PER_SAMPLE // 3,200 bytes
    const val MAX_WS_QUEUE_BYTES = 256L * 1024L
}

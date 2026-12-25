package io.github.odriew3j.meetp.media.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import io.github.odriew3j.meetp.domain.util.PcmJitterBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Plays each remote sender on a dedicated [AudioTrack] backed by a [PcmJitterBuffer].
 *
 * Isolating tracks per sender avoids manual PCM mixing distortion and lets us mute or
 * drop a single participant cleanly while capping jitter latency at ~500 ms.
 */
@Singleton
class AudioPlaybackEngine @Inject constructor() {

    private class SenderChannel(
        val track: AudioTrack,
        val jitterBuffer: PcmJitterBuffer = PcmJitterBuffer(),
        var job: Job? = null,
        @Volatile var locallyMuted: Boolean = false,
    )

    private val channels = ConcurrentHashMap<String, SenderChannel>()
    private var scope: CoroutineScope? = null

    @Volatile
    private var isPaused: Boolean = false

    fun start(parentScope: CoroutineScope) {
        if (scope == null) {
            scope = CoroutineScope(parentScope.coroutineContext + SupervisorJob() + Dispatchers.IO)
        }
    }

    /** Queues an incoming PCM frame (16 kHz mono Int16 LE) for [sender]. */
    fun enqueue(sender: String, pcmBytes: ByteArray) {
        if (pcmBytes.isEmpty()) return
        val existing = channels[sender]
        if (existing != null) {
            if (existing.locallyMuted || isPaused) return
            synchronized(existing.jitterBuffer) {
                existing.jitterBuffer.push(pcmBytes)
            }
            return
        }

        val activeScope = scope ?: return
        val created = createChannel(activeScope, sender) ?: return
        val installed = channels.putIfAbsent(sender, created)
        val target = if (installed == null) {
            created
        } else {
            releaseChannel(created)
            installed
        }
        if (target.locallyMuted || isPaused) return
        synchronized(target.jitterBuffer) {
            target.jitterBuffer.push(pcmBytes)
        }
    }

    fun setLocallyMuted(sender: String, muted: Boolean) {
        val channel = channels[sender] ?: return
        channel.locallyMuted = muted
        if (muted) {
            synchronized(channel.jitterBuffer) { channel.jitterBuffer.clear() }
            runCatching { channel.track.flush() }
        }
    }

    fun setPaused(paused: Boolean) {
        isPaused = paused
        channels.values.forEach { channel ->
            if (paused) {
                synchronized(channel.jitterBuffer) { channel.jitterBuffer.clear() }
                runCatching { channel.track.pause() }
                runCatching { channel.track.flush() }
            } else {
                runCatching { channel.track.play() }
            }
        }
    }

    fun removeSender(sender: String) {
        channels.remove(sender)?.let(::releaseChannel)
    }

    fun releaseAll() {
        val entries = channels.values.toList()
        channels.clear()
        entries.forEach(::releaseChannel)
        scope = null
        isPaused = false
    }

    private fun createChannel(activeScope: CoroutineScope, sender: String): SenderChannel? {
        val minBuf = AudioTrack.getMinBufferSize(
            AudioConstants.SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf == AudioTrack.ERROR || minBuf == AudioTrack.ERROR_BAD_VALUE) return null

        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(AudioConstants.SAMPLE_RATE_HZ)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(maxOf(minBuf * 2, AudioConstants.CHUNK_BYTES * 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: UnsupportedOperationException) {
            return null
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            return null
        }

        val channel = SenderChannel(track = track)
        runCatching { if (!isPaused) track.play() }

        channel.job = activeScope.launch {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            while (isActive && channels[sender] === channel) {
                if (channel.locallyMuted || isPaused) {
                    delay(40L)
                    continue
                }
                val chunk = synchronized(channel.jitterBuffer) {
                    channel.jitterBuffer.poll(AudioConstants.CHUNK_BYTES)
                }
                if (chunk == null) {
                    delay(20L)
                    continue
                }
                val written = track.write(chunk, 0, chunk.size, AudioTrack.WRITE_BLOCKING)
                if (written < 0) {
                    delay(25L)
                }
            }
        }
        return channel
    }

    private fun releaseChannel(channel: SenderChannel) {
        channel.job?.cancel()
        channel.job = null
        synchronized(channel.jitterBuffer) { channel.jitterBuffer.clear() }
        runCatching { channel.track.pause() }
        runCatching { channel.track.flush() }
        runCatching { channel.track.stop() }
        runCatching { channel.track.release() }
    }
}

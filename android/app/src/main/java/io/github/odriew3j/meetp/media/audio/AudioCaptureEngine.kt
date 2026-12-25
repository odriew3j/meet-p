package io.github.odriew3j.meetp.media.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Captures 16 kHz mono signed 16-bit LE PCM from the microphone using `VOICE_COMMUNICATION`,
 * attaching hardware AEC and NS when supported by the device.
 *
 * Audio is read in 100 ms (1600-sample / 3200-byte) chunks so we send 10 frames/sec,
 * staying well within the Meet-P server's 60 binary frames/sec rate limit.
 */
@Singleton
class AudioCaptureEngine @Inject constructor() {

    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var captureJob: Job? = null

    @Volatile
    var isCapturing: Boolean = false
        private set

    /**
     * Starts capturing microphone PCM on [Dispatchers.IO].
     *
     * Caller must verify `RECORD_AUDIO` permission first; any [SecurityException] or missing
     * hardware returns `false` so the app degrades cleanly to chat-only.
     */
    @SuppressLint("MissingPermission")
    @Synchronized
    fun start(
        scope: CoroutineScope,
        onChunk: (ByteArray) -> Unit,
    ): Boolean {
        if (isCapturing) return true

        val minBuf = AudioRecord.getMinBufferSize(
            AudioConstants.SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf == AudioRecord.ERROR || minBuf == AudioRecord.ERROR_BAD_VALUE) {
            return false
        }

        val bufferSize = maxOf(minBuf * 2, AudioConstants.CHUNK_BYTES * 2)
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                AudioConstants.SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize,
            )
        } catch (_: SecurityException) {
            return false
        } catch (_: IllegalArgumentException) {
            return false
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return false
        }

        attachEffects(record.audioSessionId)

        return try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                releaseEffects()
                record.release()
                return false
            }
            audioRecord = record
            isCapturing = true
            captureJob = scope.launch(Dispatchers.IO) {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                val chunk = ByteArray(AudioConstants.CHUNK_BYTES)
                while (isActive && isCapturing) {
                    var offset = 0
                    while (offset < chunk.size && isActive && isCapturing) {
                        val read = record.read(chunk, offset, chunk.size - offset)
                        if (read > 0) {
                            offset += read
                        } else if (read == AudioRecord.ERROR_INVALID_OPERATION ||
                            read == AudioRecord.ERROR_BAD_VALUE ||
                            read == AudioRecord.ERROR_DEAD_OBJECT
                        ) {
                            return@launch
                        }
                    }
                    if (offset == chunk.size && isCapturing) {
                        // Copy before emitting so the next read never races the WebSocket queue.
                        onChunk(chunk.copyOf())
                    }
                }
            }
            true
        } catch (_: IllegalStateException) {
            stop()
            false
        } catch (_: SecurityException) {
            stop()
            false
        }
    }

    @Synchronized
    fun stop() {
        isCapturing = false
        captureJob?.cancel()
        captureJob = null
        releaseEffects()
        audioRecord?.let { record ->
            runCatching {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
            }
            runCatching { record.release() }
        }
        audioRecord = null
    }

    private fun attachEffects(sessionId: Int) {
        if (AcousticEchoCanceler.isAvailable()) {
            runCatching {
                echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }
        }
        if (NoiseSuppressor.isAvailable()) {
            runCatching {
                noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }
        }
    }

    private fun releaseEffects() {
        echoCanceler?.let { runCatching { it.release() } }
        echoCanceler = null
        noiseSuppressor?.let { runCatching { it.release() } }
        noiseSuppressor = null
    }
}

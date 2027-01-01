package com.jarvis.assistant.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Records 16 kHz mono 16-bit PCM in 20 ms chunks (640 bytes) on an urgent-audio thread.
 * Opens VOICE_COMMUNICATION first and falls back to AudioSource.MIC if unavailable.
 */
class MicRecorder(
    private val muteInitialMs: Long = 180L,
    private val onChunk: (pcmBytes: ByteArray, level: Float) -> Unit,
    private val onError: (String) -> Unit
) {

    private val running = AtomicBoolean(false)
    private var worker: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null

    @Synchronized
    fun start(): Boolean {
        if (running.get()) return true

        val record = openWithFallback()
        if (record == null) {
            onError("microphone unavailable")
            return false
        }
        audioRecord = record

        attachEffects(record.audioSessionId)

        try {
            record.startRecording()
        } catch (_: Exception) {
            releaseRecord()
            onError("microphone failed to start")
            return false
        }

        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            // Try fallback MIC if VOICE_COMMUNICATION didn't enter RECORDING
            val fallback = tryOpen(MediaRecorder.AudioSource.MIC)
            releaseRecord()
            if (fallback != null) {
                audioRecord = fallback
                attachEffects(fallback.audioSessionId)
                try {
                    fallback.startRecording()
                } catch (_: Exception) {
                }
            }
            if (audioRecord?.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                releaseRecord()
                onError("microphone failed to record")
                return false
            }
        }

        running.set(true)
        val startTimeMs = System.currentTimeMillis()
        worker = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val buffer = ByteArray(CHUNK_BYTES)
            while (running.get()) {
                val rec = audioRecord ?: break
                val read = try {
                    rec.read(buffer, 0, CHUNK_BYTES)
                } catch (_: Exception) {
                    break
                }
                if (read > 0) {
                    val elapsed = System.currentTimeMillis() - startTimeMs
                    if (elapsed < muteInitialMs) {
                        continue
                    }
                    val payload = if (read == CHUNK_BYTES) buffer.copyOf() else buffer.copyOf(read)
                    val level = computeRmsLevel(payload, read)
                    onChunk(payload, level)
                } else if (read < 0) {
                    break
                }
            }
        }, "jarvis-mic-recorder").apply { start() }

        return true
    }

    @Synchronized
    fun stop() {
        if (!running.getAndSet(false)) {
            releaseRecord()
            return
        }
        val t = worker
        worker = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        if (t != null && t !== Thread.currentThread()) {
            try {
                t.join(400L)
            } catch (_: InterruptedException) {
            }
        }
        releaseRecord()
    }

    private fun openWithFallback(): AudioRecord? {
        return tryOpen(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            ?: tryOpen(MediaRecorder.AudioSource.MIC)
    }

    @SuppressLint("MissingPermission")
    private fun tryOpen(source: Int): AudioRecord? {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) return null
        val bufferSize = maxOf(minBuffer * 2, CHUNK_BYTES * 8)
        return try {
            val rec = AudioRecord(
                source,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
            if (rec.state == AudioRecord.STATE_INITIALIZED) rec else {
                rec.release()
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun attachEffects(sessionId: Int) {
        try {
            if (AcousticEchoCanceler.isAvailable()) {
                aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }
        } catch (_: Exception) {
        }
        try {
            if (NoiseSuppressor.isAvailable()) {
                ns = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseRecord() {
        try {
            aec?.release()
        } catch (_: Exception) {
        }
        aec = null
        try {
            ns?.release()
        } catch (_: Exception) {
        }
        ns = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
    }

    companion object {
        const val SAMPLE_RATE = 16000
        const val CHUNK_BYTES = 640 // 20 ms at 16 kHz mono 16-bit PCM

        fun computeRmsLevel(bytes: ByteArray, length: Int): Float {
            val samples = length / 2
            if (samples <= 0) return 0f
            var sumSq = 0.0
            var i = 0
            while (i + 1 < length) {
                val lo = bytes[i].toInt() and 0xFF
                val hi = bytes[i + 1].toInt()
                val sample = (hi shl 8) or lo
                val norm = sample / 32768.0
                sumSq += norm * norm
                i += 2
            }
            val rms = sqrt(sumSq / samples).toFloat()
            return (rms * 4.5f).coerceIn(0f, 1f)
        }
    }
}

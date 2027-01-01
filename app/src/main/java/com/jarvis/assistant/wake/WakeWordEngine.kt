package com.jarvis.assistant.wake

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import com.google.gson.JsonParser
import org.vosk.Model
import org.vosk.Recognizer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Offline wake-word listener using Vosk constrained to WAKE_PHRASES + [unk].
 * Ignores partial results completely and only fires on finalized exact matches.
 * Synchronous stop() releases AudioRecord and closes Recognizer before returning.
 */
class WakeWordEngine(
    private val context: Context,
    private val onWakeDetected: (phrase: String) -> Unit,
    private val onError: (String) -> Unit
) {

    private val running = AtomicBoolean(false)
    private var worker: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var recognizer: Recognizer? = null
    private var model: Model? = null

    @Synchronized
    fun start(): Boolean {
        if (running.get()) return true

        val loadedModel = model ?: VoskModelLoader.loadModel(context)
        if (loadedModel == null) {
            onError("wake model unavailable")
            return false
        }
        model = loadedModel

        val rec = try {
            Recognizer(loadedModel, SAMPLE_RATE.toFloat(), WakePhrases.VOSK_GRAMMAR_JSON)
        } catch (_: Exception) {
            onError("wake recognizer failed")
            return false
        }
        recognizer = rec

        val record = openWithFallback()
        if (record == null) {
            releaseResources()
            onError("microphone unavailable")
            return false
        }
        audioRecord = record

        try {
            record.startRecording()
        } catch (_: Exception) {
            releaseResources()
            onError("wake mic failed")
            return false
        }

        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            val fallback = tryOpen(MediaRecorder.AudioSource.MIC)
            try {
                record.release()
            } catch (_: Exception) {
            }
            audioRecord = fallback
            if (fallback != null) {
                try {
                    fallback.startRecording()
                } catch (_: Exception) {
                }
            }
            if (audioRecord?.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                releaseResources()
                onError("wake mic failed")
                return false
            }
        }

        running.set(true)
        worker = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            val buffer = ShortArray(BUFFER_SHORTS)
            while (running.get()) {
                val activeRecord = audioRecord ?: break
                val activeRecognizer = recognizer ?: break
                val read = try {
                    activeRecord.read(buffer, 0, buffer.size)
                } catch (_: Exception) {
                    break
                }
                if (read > 0 && running.get()) {
                    val finalized = try {
                        activeRecognizer.acceptWaveForm(buffer, read)
                    } catch (_: Exception) {
                        false
                    }
                    if (finalized) {
                        val phrase = extractFinalPhrase(activeRecognizer.result)
                        if (phrase != null && WakePhrases.ALL.contains(phrase)) {
                            running.set(false)
                            onWakeDetected(phrase)
                            break
                        }
                    }
                } else if (read < 0) {
                    break
                }
            }
        }, "jarvis-wake-engine").apply { start() }

        return true
    }

    /**
     * Synchronously stops recording, waits for the worker thread, releases AudioRecord,
     * and closes Recognizer so the microphone is fully free before LiveVoiceSession starts.
     */
    @Synchronized
    fun stop() {
        running.set(false)
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        val t = worker
        worker = null
        if (t != null && t !== Thread.currentThread()) {
            try {
                t.join(800L)
            } catch (_: InterruptedException) {
            }
        }
        releaseResources()
    }

    private fun extractFinalPhrase(jsonResult: String?): String? {
        if (jsonResult.isNullOrBlank()) return null
        return try {
            val text = JsonParser.parseString(jsonResult)
                .asJsonObject
                .get("text")
                ?.asString
                ?.trim()
                ?.lowercase()
            if (text.isNullOrEmpty()) null else text
        } catch (_: Exception) {
            null
        }
    }

    private fun openWithFallback(): AudioRecord? {
        return tryOpen(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            ?: tryOpen(MediaRecorder.AudioSource.MIC)
    }

    @SuppressLint("MissingPermission")
    private fun tryOpen(source: Int): AudioRecord? {
        val minBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBytes <= 0) return null
        val bufferBytes = maxOf(minBytes * 2, BUFFER_SHORTS * 4)
        return try {
            val rec = AudioRecord(
                source,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes
            )
            if (rec.state == AudioRecord.STATE_INITIALIZED) rec else {
                rec.release()
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun releaseResources() {
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null

        try {
            recognizer?.close()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    companion object {
        private const val SAMPLE_RATE = 16000
        private const val BUFFER_SHORTS = 1600 // 100 ms frames for low CPU offline spotting
    }
}

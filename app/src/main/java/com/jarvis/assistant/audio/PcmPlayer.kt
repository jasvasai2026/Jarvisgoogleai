package com.jarvis.assistant.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Low-latency 24 kHz mono 16-bit PCM streaming player with an atomic generation counter
 * for instantaneous barge-in interruption flush.
 */
class PcmPlayer(
    private val onPlaybackLevel: (Float) -> Unit = {},
    private val onPlayingChanged: (Boolean) -> Unit = {}
) {

    private data class Chunk(val generation: Int, val bytes: ByteArray)

    private val queue = LinkedBlockingQueue<Chunk>()
    private val generation = AtomicInteger(0)
    private val running = AtomicBoolean(false)
    private val playingNow = AtomicBoolean(false)
    private val lastAudioWrittenMs = AtomicLong(0L)

    private var track: AudioTrack? = null
    private var worker: Thread? = null

    @Synchronized
    fun start() {
        if (running.get()) return
        val minBuffer = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(SAMPLE_RATE / 5)

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()

        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(minBuffer * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()

        track = audioTrack
        audioTrack.play()

        running.set(true)
        worker = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            while (running.get()) {
                val chunk = try {
                    queue.poll(40L, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    continue
                }
                if (chunk == null) {
                    val idleMs = System.currentTimeMillis() - lastAudioWrittenMs.get()
                    if (playingNow.get() && idleMs > 180L) {
                        playingNow.set(false)
                        onPlaybackLevel(0f)
                        onPlayingChanged(false)
                    }
                    continue
                }
                if (chunk.generation != generation.get()) {
                    continue
                }
                if (!playingNow.getAndSet(true)) {
                    onPlayingChanged(true)
                }
                val level = MicRecorder.computeRmsLevel(chunk.bytes, chunk.bytes.size)
                onPlaybackLevel(level)
                val t = track ?: break
                try {
                    var offset = 0
                    while (offset < chunk.bytes.size && running.get() && chunk.generation == generation.get()) {
                        val written = t.write(chunk.bytes, offset, chunk.bytes.size - offset, AudioTrack.WRITE_BLOCKING)
                        if (written <= 0) break
                        offset += written
                    }
                    lastAudioWrittenMs.set(System.currentTimeMillis())
                } catch (_: Exception) {
                }
            }
            if (playingNow.getAndSet(false)) {
                onPlaybackLevel(0f)
                onPlayingChanged(false)
            }
        }, "jarvis-pcm-player").apply { start() }
    }

    fun enqueue(pcmBytes: ByteArray) {
        if (!running.get() || pcmBytes.isEmpty()) return
        queue.offer(Chunk(generation.get(), pcmBytes))
    }

    /**
     * Immediately drops queued audio and flushes the hardware AudioTrack buffer on barge-in.
     */
    fun interrupt() {
        generation.incrementAndGet()
        queue.clear()
        val t = track
        if (t != null) {
            try {
                t.pause()
                t.flush()
                t.play()
            } catch (_: Exception) {
            }
        }
        if (playingNow.getAndSet(false)) {
            onPlaybackLevel(0f)
            onPlayingChanged(false)
        }
    }

    fun isPlaying(): Boolean = playingNow.get() || queue.isNotEmpty()

    fun awaitDrain(timeoutMs: Long) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (running.get() && System.currentTimeMillis() < deadline) {
            if (queue.isEmpty() && !playingNow.get()) {
                return
            }
            try {
                Thread.sleep(40L)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    @Synchronized
    fun release() {
        running.set(false)
        generation.incrementAndGet()
        queue.clear()
        val t = worker
        worker = null
        if (t != null && t !== Thread.currentThread()) {
            try {
                t.join(350L)
            } catch (_: InterruptedException) {
            }
        }
        try {
            track?.pause()
            track?.flush()
            track?.stop()
        } catch (_: Exception) {
        }
        try {
            track?.release()
        } catch (_: Exception) {
        }
        track = null
        if (playingNow.getAndSet(false)) {
            onPlaybackLevel(0f)
            onPlayingChanged(false)
        }
    }

    companion object {
        const val SAMPLE_RATE = 24000
    }
}

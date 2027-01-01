package com.jarvis.assistant.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/**
 * Plays a brief, understated two-tone synthetic chime while connecting.
 */
object ChimePlayer {

    private const val SAMPLE_RATE = 24000

    fun playConnectingChime() {
        Thread({
            try {
                val tone1 = buildTone(523.25, 0.065, 0.14)
                val gap = ShortArray((SAMPLE_RATE * 0.025).toInt())
                val tone2 = buildTone(659.25, 0.095, 0.14)
                val total = ShortArray(tone1.size + gap.size + tone2.size)
                tone1.copyInto(total, 0)
                gap.copyInto(total, tone1.size)
                tone2.copyInto(total, tone1.size + gap.size)

                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()

                val format = AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()

                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(total.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(total, 0, total.size)
                track.play()
                Thread.sleep(240L)
                track.stop()
                track.release()
            } catch (_: Exception) {
            }
        }, "jarvis-chime").start()
    }

    private fun buildTone(freqHz: Double, durationSec: Double, amplitude: Double): ShortArray {
        val samples = (SAMPLE_RATE * durationSec).toInt()
        val out = ShortArray(samples)
        val fadeSamples = (SAMPLE_RATE * 0.012).toInt().coerceAtLeast(1)
        for (i in 0 until samples) {
            val env = when {
                i < fadeSamples -> i.toDouble() / fadeSamples
                i > samples - fadeSamples -> (samples - i).toDouble() / fadeSamples
                else -> 1.0
            }
            val value = sin(2.0 * PI * freqHz * i / SAMPLE_RATE) * amplitude * env
            out[i] = (value * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }
}

package com.jarvis.assistant.live

import android.content.Context
import android.util.Base64
import com.google.gson.JsonObject
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.audio.PcmPlayer
import com.jarvis.assistant.data.JarvisVoice
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Opens a short Gemini Live session for the chosen voice, asks it to say
 * "Hi, this is my new voice.", streams the audio reply, and closes cleanly.
 */
class VoicePreviewPlayer(
    context: Context,
    private val onFinished: (error: String?) -> Unit
) {

    private val router = AudioSessionRouter(context)
    private val pcmPlayer = PcmPlayer()
    private val stopped = AtomicBoolean(false)

    @Volatile
    private var client: GeminiLiveClient? = null

    fun play(apiKey: String, voice: JarvisVoice) {
        if (apiKey.isBlank()) {
            onFinished("add your api key first")
            return
        }
        stopped.set(false)
        router.activate()
        pcmPlayer.start()

        val wsClient = GeminiLiveClient(object : GeminiLiveClient.Listener {
            override fun onOpen() {
                if (stopped.get()) return
                client?.sendSetup(
                    voiceName = voice.apiName,
                    systemInstructionText = "You are Jarvis. Speak naturally and concisely.",
                    functionDeclarations = null
                )
            }

            override fun onJsonMessage(json: JsonObject) {
                if (stopped.get()) return
                if (json.has("setupComplete")) {
                    client?.sendUserTextTurn("Say only: Hi, this is my new voice.")
                    return
                }
                val serverContent = json.getAsJsonObject("serverContent") ?: return
                val modelTurn = serverContent.getAsJsonObject("modelTurn")
                val parts = modelTurn?.getAsJsonArray("parts")
                if (parts != null) {
                    for (i in 0 until parts.size()) {
                        val inlineData = parts[i].asJsonObject.getAsJsonObject("inlineData") ?: continue
                        val mime = inlineData.get("mimeType")?.asString.orEmpty()
                        if (mime.startsWith("audio/pcm")) {
                            val b64 = inlineData.get("data")?.asString.orEmpty()
                            if (b64.isNotEmpty()) {
                                pcmPlayer.enqueue(Base64.decode(b64, Base64.NO_WRAP))
                            }
                        }
                    }
                }
                if (serverContent.get("turnComplete")?.asBoolean == true) {
                    Thread({
                        pcmPlayer.awaitDrain(6_000L)
                        finish(null)
                    }, "jarvis-preview-drain").start()
                }
            }

            override fun onClosing(code: Int, reason: String) {
                if (!stopped.get()) {
                    val label = if (code != 1000 && code != 1001) "preview failed ($code)" else null
                    finish(label)
                }
            }

            override fun onClosed(code: Int, reason: String) {
                if (!stopped.get()) finish(null)
            }

            override fun onFailure(message: String, httpCode: Int?) {
                if (!stopped.get()) finish(message)
            }
        })
        client = wsClient
        wsClient.connect(apiKey)

        // Safety cap so preview never leaks an open socket
        Thread({
            try {
                Thread.sleep(15_000L)
            } catch (_: InterruptedException) {
                return@Thread
            }
            if (!stopped.get()) finish(null)
        }, "jarvis-preview-timeout").start()
    }

    fun stop() {
        finish(null)
    }

    private fun finish(error: String?) {
        if (!stopped.compareAndSet(false, true)) return
        client?.close()
        client = null
        pcmPlayer.release()
        router.release()
        onFinished(error)
    }
}

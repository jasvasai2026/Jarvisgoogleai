package com.jarvis.assistant.live

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit

/**
 * Low-level OkHttp WebSocket wrapper for Gemini Live BidiGenerateContent.
 * Handles BOTH text and binary UTF-8 JSON frames and preserves close/HTTP error codes.
 */
class GeminiLiveClient(
    private val listener: Listener
) {

    interface Listener {
        fun onOpen()
        fun onJsonMessage(json: JsonObject)
        fun onClosing(code: Int, reason: String)
        fun onClosed(code: Int, reason: String)
        fun onFailure(message: String, httpCode: Int?)
    }

    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    fun connect(apiKey: String) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            listener.onFailure("api key missing", null)
            return
        }
        val request = Request.Builder()
            .url(GeminiLiveConfig.buildEndpoint(cleanKey))
            .build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                listener.onOpen()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                dispatchJson(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                dispatchJson(bytes.utf8())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                listener.onClosing(code, reason)
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                listener.onClosed(code, reason)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val httpCode = response?.code
                val msg = when {
                    httpCode != null -> "connection failed ($httpCode)"
                    !t.message.isNullOrBlank() -> sanitizeMessage(t.message!!)
                    else -> "connection failed"
                }
                listener.onFailure(msg, httpCode)
            }
        })
    }

    private fun dispatchJson(raw: String) {
        try {
            val element = JsonParser.parseString(raw)
            if (element.isJsonObject) {
                listener.onJsonMessage(element.asJsonObject)
            }
        } catch (_: Exception) {
        }
    }

    fun sendSetup(
        voiceName: String,
        systemInstructionText: String?,
        functionDeclarations: JsonArray?
    ): Boolean {
        val setup = JsonObject().apply {
            addProperty("model", GeminiLiveConfig.MODEL_ID)

            val genConfig = JsonObject().apply {
                val modalities = JsonArray().apply { add("AUDIO") }
                add("responseModalities", modalities)
                val speechConfig = JsonObject().apply {
                    val voiceConfig = JsonObject().apply {
                        val prebuilt = JsonObject().apply {
                            addProperty("voiceName", voiceName)
                        }
                        add("prebuiltVoiceConfig", prebuilt)
                    }
                    add("voiceConfig", voiceConfig)
                }
                add("speechConfig", speechConfig)
            }
            add("generationConfig", genConfig)

            if (!systemInstructionText.isNullOrBlank()) {
                val sys = JsonObject().apply {
                    val parts = JsonArray().apply {
                        add(JsonObject().apply { addProperty("text", systemInstructionText) })
                    }
                    add("parts", parts)
                }
                add("systemInstruction", sys)
            }

            val vad = JsonObject().apply {
                val autoDetect = JsonObject().apply {
                    addProperty("disabled", false)
                    addProperty("silenceDurationMs", 600)
                }
                add("automaticActivityDetection", autoDetect)
            }
            add("realtimeInputConfig", vad)
            add("inputAudioTranscription", JsonObject())

            if (functionDeclarations != null && functionDeclarations.size() > 0) {
                val toolsArr = JsonArray().apply {
                    val toolObj = JsonObject().apply {
                        add("functionDeclarations", functionDeclarations)
                    }
                    add(toolObj)
                }
                add("tools", toolsArr)
            }
        }

        val root = JsonObject().apply { add("setup", setup) }
        return sendRaw(root.toString())
    }

    fun sendAudioChunk(base64Pcm16k: String): Boolean {
        val audio = JsonObject().apply {
            addProperty("mimeType", "audio/pcm;rate=16000")
            addProperty("data", base64Pcm16k)
        }
        val realtime = JsonObject().apply { add("audio", audio) }
        val root = JsonObject().apply { add("realtimeInput", realtime) }
        return sendRaw(root.toString())
    }

    fun sendUserTextTurn(text: String): Boolean {
        val turns = JsonArray().apply {
            val turn = JsonObject().apply {
                addProperty("role", "user")
                val parts = JsonArray().apply {
                    add(JsonObject().apply { addProperty("text", text) })
                }
                add("parts", parts)
            }
            add(turn)
        }
        val clientContent = JsonObject().apply {
            add("turns", turns)
            addProperty("turnComplete", true)
        }
        val root = JsonObject().apply { add("clientContent", clientContent) }
        return sendRaw(root.toString())
    }

    fun sendToolResponse(responses: JsonArray): Boolean {
        val toolResponse = JsonObject().apply { add("functionResponses", responses) }
        val root = JsonObject().apply { add("toolResponse", toolResponse) }
        return sendRaw(root.toString())
    }

    private fun sendRaw(json: String): Boolean = webSocket?.send(json) ?: false

    fun close() {
        try {
            webSocket?.close(1000, "done")
        } catch (_: Exception) {
        }
        webSocket = null
    }

    private fun sanitizeMessage(raw: String): String {
        // Never leak URLs or query parameters that could contain an API key
        return raw.substringBefore("?").take(64).lowercase()
    }
}

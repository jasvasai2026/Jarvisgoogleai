package com.jarvis.assistant.live

import android.content.Context
import android.util.Base64
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.audio.ChimePlayer
import com.jarvis.assistant.audio.MicRecorder
import com.jarvis.assistant.audio.PcmPlayer
import com.jarvis.assistant.data.JarvisVoice
import com.jarvis.assistant.ui.orb.OrbState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates a full-duplex Gemini Live voice call:
 * AudioSessionRouter + MicRecorder (16 kHz) + PcmPlayer (24 kHz) + WebSocket + tools.
 */
class LiveVoiceSession(
    context: Context,
    private val apiKey: String,
    initialVoice: JarvisVoice,
    private val systemPromptProvider: () -> String,
    private val functionDeclarations: JsonArray,
    private val onToolCall: suspend (name: String, args: JsonObject) -> JsonObject,
    private val onVoiceSwitchRequested: (JarvisVoice) -> Unit,
    private val onCancelRequested: () -> Unit,
    private val onOrbState: (OrbState) -> Unit,
    private val onAudioLevel: (Float) -> Unit,
    private val onError: (String) -> Unit,
    private val onSessionEnded: () -> Unit
) {

    private val router = AudioSessionRouter(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val closed = AtomicBoolean(false)
    private val setupReady = AtomicBoolean(false)
    private val waitingForToolResponse = AtomicBoolean(false)
    private val lastActivityMs = AtomicLong(System.currentTimeMillis())
    private val lastMicVoiceMs = AtomicLong(0L)

    @Volatile
    private var currentVoice: JarvisVoice = initialVoice

    @Volatile
    private var pendingVoiceSwitch: JarvisVoice? = null

    @Volatile
    private var reconnectAttempts: Int = 0

    @Volatile
    private var client: GeminiLiveClient? = null

    @Volatile
    private var reconnecting: Boolean = false

    private var silenceJob: Job? = null

    private val pcmPlayer = PcmPlayer(
        onPlaybackLevel = { level ->
            if (!closed.get()) {
                onAudioLevel(level)
            }
        },
        onPlayingChanged = { playing ->
            if (closed.get()) return@PcmPlayer
            lastActivityMs.set(System.currentTimeMillis())
            if (playing) {
                onOrbState(OrbState.SPEAKING)
            } else if (waitingForToolResponse.get()) {
                onOrbState(OrbState.THINKING)
            } else {
                onOrbState(OrbState.LISTENING)
            }
        }
    )

    private val micRecorder = MicRecorder(
        muteInitialMs = 180L,
        onChunk = { pcmBytes, level ->
            if (closed.get()) return@MicRecorder
            if (!pcmPlayer.isPlaying()) {
                onAudioLevel(level)
            }
            if (level > 0.11f) {
                lastActivityMs.set(System.currentTimeMillis())
                lastMicVoiceMs.set(System.currentTimeMillis())
            }
            if (setupReady.get()) {
                val b64 = Base64.encodeToString(pcmBytes, Base64.NO_WRAP)
                client?.sendAudioChunk(b64)
            }
        },
        onError = { msg ->
            onError(msg)
            stop()
        }
    )

    fun start() {
        lastActivityMs.set(System.currentTimeMillis())
        onOrbState(OrbState.THINKING)
        router.activate()
        pcmPlayer.start()
        ChimePlayer.playConnectingChime()

        // Start MicRecorder right away; first 180 ms is muted to avoid chime echo.
        if (!micRecorder.start()) {
            stop()
            return
        }

        openWebSocket()
        startSilenceWatcher()
    }

    private fun openWebSocket() {
        setupReady.set(false)
        val ws = GeminiLiveClient(object : GeminiLiveClient.Listener {
            override fun onOpen() {
                if (closed.get()) return
                client?.sendSetup(
                    voiceName = currentVoice.apiName,
                    systemInstructionText = systemPromptProvider(),
                    functionDeclarations = functionDeclarations
                )
            }

            override fun onJsonMessage(json: JsonObject) {
                if (closed.get()) return
                handleServerJson(json)
            }

            override fun onClosing(code: Int, reason: String) {
                if (closed.get() || reconnecting) return
                if (code == 1007 || code == 1008 || code == 1011 || code == 1003) {
                    val detail = reason.take(28).lowercase().trim()
                    val msg = if (detail.isNotEmpty()) "live error $code: $detail" else "live error ($code)"
                    onError(msg)
                    stop()
                    return
                }
                if (code != 1000 && code != 1001) {
                    onError("closed ($code)")
                }
                stop()
            }

            override fun onClosed(code: Int, reason: String) {
                if (closed.get() || reconnecting) return
                stop()
            }

            override fun onFailure(message: String, httpCode: Int?) {
                if (closed.get() || reconnecting) return
                val isAuthError = httpCode == 401 || httpCode == 403 || httpCode == 400
                if (!isAuthError && reconnectAttempts < GeminiLiveConfig.MAX_RECONNECT_RETRIES) {
                    reconnectAttempts++
                    quietReconnect(currentVoice)
                    return
                }
                onError(message)
                stop()
            }
        })
        client = ws
        ws.connect(apiKey)
    }

    private fun handleServerJson(json: JsonObject) {
        if (json.has("setupComplete")) {
            setupReady.set(true)
            reconnecting = false
            reconnectAttempts = 0
            lastActivityMs.set(System.currentTimeMillis())
            onOrbState(OrbState.LISTENING)
            return
        }

        if (json.has("goAway")) {
            if (reconnectAttempts < GeminiLiveConfig.MAX_RECONNECT_RETRIES) {
                reconnectAttempts++
                quietReconnect(currentVoice)
            } else {
                stop()
            }
            return
        }

        if (json.has("error")) {
            val errObj = json.getAsJsonObject("error")
            val code = errObj?.get("code")?.asInt
            val msg = errObj?.get("message")?.asString?.take(36)?.lowercase() ?: "live error"
            onError(if (code != null) "$msg ($code)" else msg)
            stop()
            return
        }

        val toolCall = json.getAsJsonObject("toolCall")
        if (toolCall != null) {
            handleToolCall(toolCall)
            return
        }

        val serverContent = json.getAsJsonObject("serverContent") ?: return

        val inputTx = serverContent.getAsJsonObject("inputTranscription")
        val heardText = inputTx?.get("text")?.asString?.lowercase().orEmpty()
        if (heardText.isNotBlank()) {
            lastActivityMs.set(System.currentTimeMillis())
            if (isStopPhrase(heardText)) {
                onCancelRequested()
            }
        }

        if (serverContent.get("interrupted")?.asBoolean == true) {
            pcmPlayer.interrupt()
            onOrbState(OrbState.LISTENING)
            lastActivityMs.set(System.currentTimeMillis())
            val pending = pendingVoiceSwitch
            if (pending != null) {
                pendingVoiceSwitch = null
                quietReconnect(pending)
            }
            return
        }

        val modelTurn = serverContent.getAsJsonObject("modelTurn")
        val parts = modelTurn?.getAsJsonArray("parts")
        if (parts != null) {
            for (i in 0 until parts.size()) {
                val part = parts[i].asJsonObject
                val inlineData = part.getAsJsonObject("inlineData") ?: continue
                val mime = inlineData.get("mimeType")?.asString.orEmpty()
                if (mime.startsWith("audio/pcm")) {
                    val b64 = inlineData.get("data")?.asString.orEmpty()
                    if (b64.isNotEmpty()) {
                        lastActivityMs.set(System.currentTimeMillis())
                        pcmPlayer.enqueue(Base64.decode(b64, Base64.NO_WRAP))
                    }
                }
            }
        }

        if (serverContent.get("turnComplete")?.asBoolean == true) {
            lastActivityMs.set(System.currentTimeMillis())
            val pending = pendingVoiceSwitch
            if (pending != null) {
                pendingVoiceSwitch = null
                scope.launch {
                    pcmPlayer.awaitDrain(5_000L)
                    if (!closed.get()) {
                        quietReconnect(pending)
                    }
                }
            }
        }
    }

    private fun handleToolCall(toolCall: JsonObject) {
        val calls = toolCall.getAsJsonArray("functionCalls") ?: return
        if (calls.size() == 0) return

        waitingForToolResponse.set(true)
        onOrbState(OrbState.THINKING)
        lastActivityMs.set(System.currentTimeMillis())

        scope.launch {
            val responses = JsonArray()
            for (i in 0 until calls.size()) {
                val call = calls[i].asJsonObject
                val id = call.get("id")?.asString
                val name = call.get("name")?.asString.orEmpty()
                val args = call.getAsJsonObject("args") ?: JsonObject()

                val result = onToolCall(name, args)
                lastActivityMs.set(System.currentTimeMillis())

                if (name == "set_voice" && result.get("ok")?.asBoolean == true) {
                    val switched = JarvisVoice.fromName(result.get("voice")?.asString)
                    if (switched != null && switched != currentVoice) {
                        pendingVoiceSwitch = switched
                        onVoiceSwitchRequested(switched)
                    }
                }

                val resp = JsonObject().apply {
                    if (!id.isNullOrBlank()) addProperty("id", id)
                    addProperty("name", name)
                    add("response", result)
                }
                responses.add(resp)
            }
            waitingForToolResponse.set(false)
            if (!closed.get()) {
                client?.sendToolResponse(responses)
                if (!pcmPlayer.isPlaying()) {
                    onOrbState(OrbState.LISTENING)
                }
            }
        }
    }

    private fun quietReconnect(targetVoice: JarvisVoice) {
        if (closed.get()) return
        reconnecting = true
        currentVoice = targetVoice
        setupReady.set(false)
        val old = client
        client = null
        old?.close()
        scope.launch {
            delay(150L)
            if (!closed.get()) {
                openWebSocket()
            }
        }
    }

    private fun startSilenceWatcher() {
        silenceJob?.cancel()
        silenceJob = scope.launch {
            while (!closed.get()) {
                delay(500L)
                if (pcmPlayer.isPlaying() || waitingForToolResponse.get()) {
                    lastActivityMs.set(System.currentTimeMillis())
                    continue
                }
                val idleMs = System.currentTimeMillis() - lastActivityMs.get()
                if (idleMs >= GeminiLiveConfig.SILENCE_TIMEOUT_MS) {
                    stop()
                    return@launch
                }
            }
        }
    }

    private fun isStopPhrase(text: String): Boolean {
        val clean = text.trim()
        return clean == "stop" ||
            clean == "cancel" ||
            clean.contains("never mind") ||
            clean.contains("nevermind") ||
            clean.contains("stop that") ||
            clean.contains("cancel that")
    }

    fun stop() {
        if (!closed.compareAndSet(false, true)) return
        silenceJob?.cancel()
        silenceJob = null
        setupReady.set(false)
        client?.close()
        client = null
        micRecorder.stop()
        pcmPlayer.release()
        router.release()
        scope.cancel()
        onAudioLevel(0f)
        onOrbState(OrbState.STANDBY)
        onSessionEnded()
    }
}

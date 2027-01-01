package com.jarvis.assistant.live

import com.google.gson.JsonObject
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Tests a Gemini API key by opening a real Gemini Live WebSocket, awaiting setupComplete
 * (9s timeout), closing cleanly, and returning "ok" or "failed".
 */
object ApiKeyTester {

    suspend fun testKey(apiKey: String, voiceName: String): String {
        val clean = apiKey.trim()
        if (clean.isEmpty()) return "failed"

        val result = withTimeoutOrNull(GeminiLiveConfig.SETUP_TEST_TIMEOUT_MS) {
            suspendCancellableCoroutine<String> { cont ->
                val done = AtomicBoolean(false)
                lateinit var client: GeminiLiveClient

                fun finish(value: String) {
                    if (done.compareAndSet(false, true)) {
                        client.close()
                        if (cont.isActive) cont.resume(value)
                    }
                }

                client = GeminiLiveClient(object : GeminiLiveClient.Listener {
                    override fun onOpen() {
                        client.sendSetup(
                            voiceName = voiceName,
                            systemInstructionText = "Reply briefly.",
                            functionDeclarations = null
                        )
                    }

                    override fun onJsonMessage(json: JsonObject) {
                        if (json.has("setupComplete")) {
                            finish("ok")
                        } else if (json.has("error")) {
                            finish("failed")
                        }
                    }

                    override fun onClosing(code: Int, reason: String) {
                        finish("failed")
                    }

                    override fun onClosed(code: Int, reason: String) {
                        finish("failed")
                    }

                    override fun onFailure(message: String, httpCode: Int?) {
                        finish("failed")
                    }
                })

                cont.invokeOnCancellation {
                    if (done.compareAndSet(false, true)) {
                        client.close()
                    }
                }

                client.connect(clean)
            }
        }
        return result ?: "failed"
    }
}

package com.jarvis.assistant.live

object GeminiLiveConfig {
    const val WS_BASE_URL =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    const val MODEL_ID = "models/gemini-3.1-flash-live-preview"

    const val SILENCE_TIMEOUT_MS = 10_000L
    const val SETUP_TEST_TIMEOUT_MS = 9_000L
    const val MAX_RECONNECT_RETRIES = 2

    fun buildEndpoint(apiKey: String): String = "$WS_BASE_URL?key=${apiKey.trim()}"
}

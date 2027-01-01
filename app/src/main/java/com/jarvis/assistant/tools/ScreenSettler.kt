package com.jarvis.assistant.tools

import com.jarvis.assistant.service.JarvisAccessibilityService
import kotlinx.coroutines.delay

/**
 * Waits ~300 ms after an action, then polls every 100 ms until the SHA-256 screen signature
 * stays unchanged for 250 ms or a 1.5s timeout elapses.
 */
object ScreenSettler {

    private const val INITIAL_WAIT_MS = 300L
    private const val POLL_INTERVAL_MS = 100L
    private const val STABLE_WINDOW_MS = 250L
    private const val MAX_WAIT_MS = 1_500L

    data class SettledResult(
        val snapshot: ScreenSnapshot?,
        val screenChanged: Boolean,
        val loading: Boolean
    )

    suspend fun waitForSettle(
        service: JarvisAccessibilityService,
        beforeSignature: String?
    ): SettledResult {
        delay(INITIAL_WAIT_MS)
        val startMs = System.currentTimeMillis()
        var lastSnap = ScreenInspector.capture(service)
        var lastSig = lastSnap?.signature
        var stableSinceMs = System.currentTimeMillis()

        while (System.currentTimeMillis() - startMs < MAX_WAIT_MS) {
            delay(POLL_INTERVAL_MS)
            val snap = ScreenInspector.capture(service)
            val sig = snap?.signature
            if (sig == lastSig) {
                if (System.currentTimeMillis() - stableSinceMs >= STABLE_WINDOW_MS) {
                    val stillLoading = snap?.loading == true
                    val changed = beforeSignature != null && sig != null && sig != beforeSignature
                    return SettledResult(snap, changed, stillLoading)
                }
            } else {
                lastSnap = snap
                lastSig = sig
                stableSinceMs = System.currentTimeMillis()
            }
        }

        val changed = beforeSignature != null && lastSig != null && lastSig != beforeSignature
        return SettledResult(lastSnap, changed, loading = true)
    }
}

package com.jarvis.assistant.service

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.content.Context
import android.view.accessibility.AccessibilityEvent

/**
 * Accessibility bridge providing a dedicated HandlerThread for inspecting the active window
 * and executing gestures/node actions requested by ToolDispatcher.
 */
class JarvisAccessibilityService : AccessibilityService() {

    private var inspectorThread: HandlerThread? = null

    @Volatile
    var inspectorHandler: Handler? = null
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        val thread = HandlerThread("jarvis-screen-inspector").apply { start() }
        inspectorThread = thread
        inspectorHandler = Handler(thread.looper)
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen state is pulled on-demand by ScreenInspector.
    }

    override fun onInterrupt() {
        // No continuous feedback stream to interrupt.
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        inspectorHandler = null
        inspectorThread?.quitSafely()
        inspectorThread = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        var instance: JarvisAccessibilityService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val target = "${context.packageName}/${JarvisAccessibilityService::class.java.name}"
            val shortTarget = "${context.packageName}/.service.JarvisAccessibilityService"
            return enabledServices.split(':').any {
                it.equals(target, ignoreCase = true) || it.equals(shortTarget, ignoreCase = true)
            }
        }
    }
}

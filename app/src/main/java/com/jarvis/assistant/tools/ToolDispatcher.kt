package com.jarvis.assistant.tools

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.google.gson.JsonObject
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.JarvisVoice
import com.jarvis.assistant.service.JarvisAccessibilityService
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class ToolAuditEntry(
    val timestampMs: Long,
    val tool: String,
    val ok: Boolean
)

/**
 * Executes all 16 tools with code-enforced safety:
 * - Blocked apps/text/Luhn cards
 * - Confirmation gates for risky taps and uncalled contacts
 * - 25-step budget, 3-repeat stuck detector, 5s timeout, Stop cancel flag
 * - In-memory ring buffer of last 50 (timestamp, tool, ok) entries (never logs text or key)
 */
class ToolDispatcher(
    private val context: Context,
    private val prefs: JarvisPreferences,
    private val onTaskStateChanged: (working: Boolean) -> Unit
) {

    private val directTools = DirectTools(context, prefs)
    private val cancelFlag = AtomicBoolean(false)
    private val stepCount = AtomicInteger(0)

    private var lastSnapshot: ScreenSnapshot? = null
    private var lastActionFingerprint: String = ""
    private var repeatCount: Int = 0
    private val auditLog = ArrayDeque<ToolAuditEntry>(MAX_AUDIT_ENTRIES)

    fun resetTaskBudget() {
        cancelFlag.set(false)
        stepCount.set(0)
        lastActionFingerprint = ""
        repeatCount = 0
        onTaskStateChanged(false)
    }

    fun requestCancel() {
        cancelFlag.set(true)
        onTaskStateChanged(false)
    }

    fun getAuditSnapshot(): List<ToolAuditEntry> = synchronized(auditLog) { auditLog.toList() }

    suspend fun dispatch(name: String, args: JsonObject): JsonObject {
        if (cancelFlag.get() && name != "task_done" && name != "set_voice") {
            return record(name, err("cancelled", "The user stopped this task."))
        }

        if (isScreenTool(name)) {
            val steps = stepCount.incrementAndGet()
            if (steps > MAX_STEPS) {
                onTaskStateChanged(false)
                return record(name, err("step_limit", "Reached the 25-step limit. Stop and tell the user what blocked you."))
            }
            onTaskStateChanged(true)
        }

        val fingerprint = "$name:${args.get("number")}:${args.get("direction")}:${args.get("key")}"
        if (isScreenMutatingTool(name)) {
            if (fingerprint == lastActionFingerprint) {
                repeatCount++
                if (repeatCount >= MAX_REPEATS) {
                    return record(name, err("stuck", "Same action repeated 3 times. Try a different element or tell the user."))
                }
            } else {
                lastActionFingerprint = fingerprint
                repeatCount = 1
            }
        }

        val result = withTimeoutOrNull(TOOL_TIMEOUT_MS) {
            when (name) {
                "inspect_screen" -> inspectScreen()
                "tap" -> tap(args)
                "type_text" -> typeText(args)
                "scroll" -> scroll(args)
                "press_key" -> pressKey(args)
                "wait" -> waitAndInspect(args)
                "open_app" -> directTools.openApp(args.str("app_name"))
                "open_url" -> directTools.openUrl(args.str("url"))
                "media_control" -> directTools.mediaControl(args.str("action"))
                "set_volume" -> directTools.setVolume(args.intOrNull("percent"), args.strOrNull("direction"))
                "set_flashlight" -> directTools.setFlashlight(args.bool("on", false))
                "set_alarm" -> directTools.setAlarm(args.intOrNull("hour") ?: 7, args.intOrNull("minute") ?: 0, args.strOrNull("label"))
                "set_timer" -> directTools.setTimer(args.intOrNull("seconds") ?: 60, args.strOrNull("label"))
                "call_contact" -> directTools.callContact(args.str("name"), args.bool("user_confirmed", false))
                "set_voice" -> setVoice(args.str("name"))
                "task_done" -> taskDone(args.str("summary"))
                else -> err("unknown_tool", "Unknown tool: $name")
            }
        } ?: err("timeout", "Tool timed out after 5 seconds.")

        return record(name, result)
    }

    private fun inspectScreen(): JsonObject {
        val service = JarvisAccessibilityService.instance
            ?: return err("accessibility_off", "Phone control is off. Ask the user to enable Jarvis in Accessibility settings.")
        val snap = ScreenInspector.capture(service)
            ?: return err("screen_unavailable", "Could not read the current screen.")
        if (BlockedApps.isPackageOrNameBlocked(snap.packageName, snap.appLabel)) {
            return err("blocked_app", "Banking, payment, wallet, authenticator, and password apps are blocked.")
        }
        lastSnapshot = snap
        return snapshotToJson(snap, screenChanged = true)
    }

    private suspend fun tap(args: JsonObject): JsonObject {
        val service = JarvisAccessibilityService.instance
            ?: return err("accessibility_off", "Phone control is off.")
        val number = args.intOrNull("number")
            ?: return err("missing_number", "Pass the element number and exact label.")
        val label = args.str("label")
        val mode = args.str("mode").ifEmpty { "tap" }
        val userConfirmed = args.bool("user_confirmed", false)

        val current = ScreenInspector.capture(service)
            ?: return err("screen_unavailable", "Could not read the current screen.")
        if (BlockedApps.isPackageOrNameBlocked(current.packageName, current.appLabel)) {
            return err("blocked_app", "This app is blocked for safety.")
        }

        val prev = lastSnapshot
        if (prev == null || prev.signature != current.signature) {
            lastSnapshot = current
            return snapshotToJson(current, screenChanged = false).apply {
                addProperty("ok", false)
                addProperty("error", "stale_screen")
                addProperty("hint", "The screen changed. Pick from the updated elements list.")
            }
        }

        val element = current.elements.firstOrNull { it.number == number }
            ?: return err("label_mismatch", "Element [$number] is no longer on screen. Look again.")
        if (!element.label.equals(label.trim(), ignoreCase = true)) {
            return err("label_mismatch", "Element [$number] is \"${element.label}\", not \"$label\". Look again.")
        }

        if (BlockedApps.isRiskyTapLabel(element.label) && !userConfirmed) {
            return err(
                "needs_confirmation",
                "Ask the user to confirm before tapping \"${element.label}\", then pass user_confirmed=true."
            )
        }

        val beforeSig = current.signature
        val acted = if (mode.equals("long_press", true)) {
            element.node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK) ||
                performTapGesture(service, element, longPress = true)
        } else {
            element.node.performAction(AccessibilityNodeInfo.ACTION_CLICK) ||
                performTapGesture(service, element, longPress = false)
        }

        if (!acted) {
            return err("tap_failed", "Could not tap \"${element.label}\".")
        }

        val settled = ScreenSettler.waitForSettle(service, beforeSig)
        val after = settled.snapshot ?: return err("screen_unavailable", "Screen closed after tap.")
        lastSnapshot = after
        return snapshotToJson(after, screenChanged = settled.screenChanged, loadingOverride = settled.loading)
    }

    private suspend fun typeText(args: JsonObject): JsonObject {
        val service = JarvisAccessibilityService.instance
            ?: return err("accessibility_off", "Phone control is off.")
        val number = args.intOrNull("number")
            ?: return err("missing_number", "Pass the element number and exact label.")
        val label = args.str("label")
        val text = args.str("text")
        val submit = args.bool("submit", false)
        val clearFirst = args.bool("clear_first", true)

        val current = ScreenInspector.capture(service)
            ?: return err("screen_unavailable", "Could not read the current screen.")
        if (BlockedApps.isPackageOrNameBlocked(current.packageName, current.appLabel)) {
            return err("blocked_app", "This app is blocked for safety.")
        }

        val prev = lastSnapshot
        if (prev == null || prev.signature != current.signature) {
            lastSnapshot = current
            return snapshotToJson(current, screenChanged = false).apply {
                addProperty("ok", false)
                addProperty("error", "stale_screen")
                addProperty("hint", "The screen changed. Look at the updated elements list.")
            }
        }

        val element = current.elements.firstOrNull { it.number == number }
            ?: return err("label_mismatch", "Element [$number] not found.")
        if (!element.label.equals(label.trim(), ignoreCase = true)) {
            return err("label_mismatch", "Element [$number] is \"${element.label}\", not \"$label\".")
        }

        if (BlockedApps.isSensitiveField(element.isPassword, element.label) ||
            BlockedApps.containsLuhnCardNumber(text)
        ) {
            return err("blocked_text", "Typing passwords, PINs, CVVs, or card numbers is blocked.")
        }

        element.node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (clearFirst) {
            val emptyArgs = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
            }
            element.node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, emptyArgs)
        }

        val setArgs = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val typed = element.node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, setArgs)
        if (!typed) {
            return err("type_failed", "Could not enter text in \"${element.label}\".")
        }

        if (submit) {
            val enterAction = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER
            element.node.performAction(enterAction.id)
        }

        val settled = ScreenSettler.waitForSettle(service, current.signature)
        val after = settled.snapshot ?: current
        lastSnapshot = after
        return snapshotToJson(after, screenChanged = settled.screenChanged, loadingOverride = settled.loading)
    }

    private suspend fun scroll(args: JsonObject): JsonObject {
        val service = JarvisAccessibilityService.instance
            ?: return err("accessibility_off", "Phone control is off.")
        val direction = args.str("direction").lowercase().ifEmpty { "down" }
        val amount = args.str("amount").lowercase().ifEmpty { "medium" }

        val current = ScreenInspector.capture(service)
            ?: return err("screen_unavailable", "Could not read the current screen.")
        if (BlockedApps.isPackageOrNameBlocked(current.packageName, current.appLabel)) {
            return err("blocked_app", "This app is blocked for safety.")
        }

        val metrics = service.resources.displayMetrics
        val cx = metrics.widthPixels * 0.5f
        val cy = metrics.heightPixels * 0.5f
        val frac = when (amount) {
            "small" -> 0.22f
            "large" -> 0.42f
            else -> 0.32f
        }
        val dx = metrics.widthPixels * frac
        val dy = metrics.heightPixels * frac

        val (sx, sy, ex, ey) = when (direction) {
            "down" -> listOf(cx, cy + dy, cx, cy - dy)
            "up" -> listOf(cx, cy - dy, cx, cy + dy)
            "left" -> listOf(cx + dx, cy, cx - dx, cy)
            "right" -> listOf(cx - dx, cy, cx + dx, cy)
            else -> return err("invalid_direction", "Use up, down, left, or right.")
        }

        dispatchSwipe(service, sx, sy, ex, ey, 280L)
        val settled = ScreenSettler.waitForSettle(service, current.signature)
        val after = settled.snapshot ?: current
        lastSnapshot = after
        return snapshotToJson(after, screenChanged = settled.screenChanged, loadingOverride = settled.loading)
    }

    private suspend fun pressKey(args: JsonObject): JsonObject {
        val service = JarvisAccessibilityService.instance
            ?: return err("accessibility_off", "Phone control is off.")
        val before = ScreenInspector.capture(service)
        val action = when (args.str("key").lowercase().trim()) {
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK
            "home" -> AccessibilityService.GLOBAL_ACTION_HOME
            "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            else -> return err("invalid_key", "Use back, home, recents, or notifications.")
        }
        service.performGlobalAction(action)
        val settled = ScreenSettler.waitForSettle(service, before?.signature)
        val after = settled.snapshot ?: return JsonObject().apply {
            addProperty("ok", true)
            addProperty("screen_changed", true)
        }
        lastSnapshot = after
        return snapshotToJson(after, screenChanged = settled.screenChanged, loadingOverride = settled.loading)
    }

    private suspend fun waitAndInspect(args: JsonObject): JsonObject {
        val service = JarvisAccessibilityService.instance
            ?: return err("accessibility_off", "Phone control is off.")
        val ms = (args.intOrNull("ms") ?: 800).coerceIn(100, 2500).toLong()
        delay(ms)
        val snap = ScreenInspector.capture(service)
            ?: return err("screen_unavailable", "Could not read screen.")
        if (BlockedApps.isPackageOrNameBlocked(snap.packageName, snap.appLabel)) {
            return err("blocked_app", "This app is blocked for safety.")
        }
        lastSnapshot = snap
        return snapshotToJson(snap, screenChanged = false)
    }

    private fun setVoice(name: String): JsonObject {
        val voice = JarvisVoice.fromName(name)
            ?: return err("invalid_voice", "Choose one of: ${JarvisVoice.entries.joinToString(", ") { it.apiName }}.")
        prefs.setVoice(voice)
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("voice", voice.apiName)
        }
    }

    private fun taskDone(summary: String): JsonObject {
        resetTaskBudget()
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("summary", summary)
        }
    }

    private fun snapshotToJson(
        snap: ScreenSnapshot,
        screenChanged: Boolean,
        loadingOverride: Boolean? = null
    ): JsonObject = JsonObject().apply {
        addProperty("ok", true)
        addProperty("screen_changed", screenChanged)
        addProperty("app", snap.appLabel)
        addProperty("package", snap.packageName)
        addProperty("title", snap.title)
        addProperty("keyboard_open", snap.keyboardOpen)
        addProperty("loading", loadingOverride ?: snap.loading)
        addProperty("elements", snap.formatForModel())
    }

    private fun performTapGesture(
        service: JarvisAccessibilityService,
        element: ScreenElement,
        longPress: Boolean
    ): Boolean {
        val path = Path().apply {
            moveTo(element.bounds.exactCenterX(), element.bounds.exactCenterY())
        }
        val duration = if (longPress) 550L else 60L
        val stroke = GestureDescription.StrokeDescription(path, 0L, duration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return service.dispatchGesture(gesture, null, null)
    }

    private fun dispatchSwipe(
        service: JarvisAccessibilityService,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long
    ): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return service.dispatchGesture(gesture, null, null)
    }

    private fun isScreenTool(name: String): Boolean =
        name == "inspect_screen" || name == "tap" || name == "type_text" ||
            name == "scroll" || name == "press_key" || name == "wait"

    private fun isScreenMutatingTool(name: String): Boolean =
        name == "tap" || name == "type_text" || name == "scroll" || name == "press_key"

    private fun record(tool: String, result: JsonObject): JsonObject {
        val ok = result.get("ok")?.asBoolean == true
        synchronized(auditLog) {
            if (auditLog.size >= MAX_AUDIT_ENTRIES) {
                auditLog.removeFirst()
            }
            auditLog.addLast(ToolAuditEntry(System.currentTimeMillis(), tool, ok))
        }
        return result
    }

    private fun err(code: String, hint: String): JsonObject = JsonObject().apply {
        addProperty("ok", false)
        addProperty("error", code)
        addProperty("hint", hint)
    }

    private fun JsonObject.str(key: String): String = strOrNull(key).orEmpty()

    private fun JsonObject.strOrNull(key: String): String? =
        if (has(key) && !get(key).isJsonNull) get(key).asString else null

    private fun JsonObject.intOrNull(key: String): Int? =
        if (has(key) && !get(key).isJsonNull) {
            try {
                get(key).asInt
            } catch (_: Exception) {
                null
            }
        } else null

    private fun JsonObject.bool(key: String, default: Boolean): Boolean =
        if (has(key) && !get(key).isJsonNull) {
            try {
                get(key).asBoolean
            } catch (_: Exception) {
                default
            }
        } else default

    companion object {
        private const val MAX_STEPS = 25
        private const val MAX_REPEATS = 3
        private const val TOOL_TIMEOUT_MS = 5_000L
        private const val MAX_AUDIT_ENTRIES = 50
    }
}

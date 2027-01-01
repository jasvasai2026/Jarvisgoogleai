package com.jarvis.assistant.tools

import android.Manifest
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.view.KeyEvent
import com.google.gson.JsonObject
import com.jarvis.assistant.data.JarvisPreferences
import kotlin.math.roundToInt

class DirectTools(
    private val context: Context,
    private val prefs: JarvisPreferences
) {

    fun openApp(appName: String): JsonObject {
        val target = appName.trim()
        if (target.isEmpty()) return err("missing_app_name", "Specify which app to open.")
        if (BlockedApps.isPackageOrNameBlocked(null, target)) {
            return err("blocked_app", "Banking, payment, wallet, authenticator, and password apps are blocked.")
        }

        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcherIntent, 0)
        val match = apps.firstOrNull {
            val label = it.loadLabel(pm).toString()
            label.equals(target, ignoreCase = true)
        } ?: apps.firstOrNull {
            val label = it.loadLabel(pm).toString()
            label.contains(target, ignoreCase = true)
        } ?: return err("app_not_found", "Could not find an installed app matching \"$target\".")

        val pkg = match.activityInfo.packageName
        val label = match.loadLabel(pm).toString()
        if (BlockedApps.isPackageOrNameBlocked(pkg, label)) {
            return err("blocked_app", "That app is blocked for your safety.")
        }

        val launch = pm.getLaunchIntentForPackage(pkg)
            ?: return err("launch_failed", "App cannot be launched directly.")
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)

        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("app", label)
            addProperty("package", pkg)
        }
    }

    fun openUrl(url: String): JsonObject {
        val raw = url.trim()
        if (raw.isEmpty()) return err("missing_url", "Provide a URL to open.")
        val normalized = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) {
            raw
        } else {
            "https://$raw"
        }
        val parsed = Uri.parse(normalized)
        if (parsed.scheme != "http" && parsed.scheme != "https") {
            return err("invalid_url", "Only http and https links are allowed.")
        }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, parsed).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("url", normalized)
            }
        } catch (_: Exception) {
            err("open_url_failed", "Could not open that link.")
        }
    }

    fun mediaControl(action: String): JsonObject {
        val keyCode = when (action.lowercase().trim()) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "toggle", "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next", "skip" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev", "back" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> return err("invalid_action", "Use play, pause, toggle, next, previous, or stop.")
        }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("action", action.lowercase())
        }
    }

    fun setVolume(percent: Int?, direction: String?): JsonObject {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)
        when {
            percent != null -> {
                val clamped = percent.coerceIn(0, 100)
                val target = ((clamped / 100f) * max).roundToInt().coerceIn(0, max)
                am.setStreamVolume(stream, target, 0)
            }
            direction.equals("up", true) -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0)
            }
            direction.equals("down", true) -> {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, 0)
            }
            direction.equals("mute", true) -> {
                am.setStreamVolume(stream, 0, 0)
            }
            else -> return err("invalid_args", "Pass percent (0..100) or direction (up/down/mute).")
        }
        val newPercent = ((am.getStreamVolume(stream) * 100f) / max).roundToInt()
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("volume_percent", newPercent)
        }
    }

    fun setFlashlight(on: Boolean): JsonObject {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = try {
            cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (_: Exception) {
            null
        } ?: return err("flashlight_unavailable", "No flashlight is available on this device.")

        return try {
            cm.setTorchMode(cameraId, on)
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("on", on)
            }
        } catch (_: Exception) {
            err("flashlight_failed", "Could not toggle flashlight.")
        }
    }

    fun setAlarm(hour: Int, minute: Int, label: String?): JsonObject {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, h)
                putExtra(AlarmClock.EXTRA_MINUTES, m)
                if (!label.isNullOrBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label.trim())
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("hour", h)
                addProperty("minute", m)
                if (!label.isNullOrBlank()) addProperty("label", label.trim())
            }
        } catch (_: Exception) {
            err("alarm_failed", "No clock app handled the alarm request.")
        }
    }

    fun setTimer(seconds: Int, label: String?): JsonObject {
        val secs = seconds.coerceAtLeast(1)
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, secs)
                if (!label.isNullOrBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label.trim())
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("seconds", secs)
                if (!label.isNullOrBlank()) addProperty("label", label.trim())
            }
        } catch (_: Exception) {
            err("timer_failed", "No clock app handled the timer request.")
        }
    }

    suspend fun callContact(nameOrNumber: String, userConfirmed: Boolean): JsonObject {
        val query = nameOrNumber.trim()
        if (query.isEmpty()) return err("missing_contact", "Specify who to call.")

        val digitsOnly = query.filter { it.isDigit() || it == '+' }
        var resolvedName = query
        var resolvedNumber = if (digitsOnly.length >= 6 && query.all { it.isDigit() || it in "+-() " }) {
            digitsOnly
        } else {
            ""
        }

        if (resolvedNumber.isEmpty()) {
            val hasContactsPerm = PermissionProxyActivity.request(
                context,
                arrayOf(Manifest.permission.READ_CONTACTS)
            )
            if (!hasContactsPerm) {
                return err("permission_denied", "Contacts permission is needed to find \"$query\".")
            }
            val matches = lookupContact(query)
            if (matches.isEmpty()) {
                return err("contact_not_found", "Could not find a contact named \"$query\".")
            }
            if (matches.size > 1) {
                return JsonObject().apply {
                    addProperty("ok", false)
                    addProperty("error", "ambiguous_contact")
                    addProperty("hint", "Ask the user which contact they meant: ${matches.take(4).joinToString(", ") { it.first }}.")
                }
            }
            resolvedName = matches.first().first
            resolvedNumber = matches.first().second
        }

        val normalized = normalizeNumber(resolvedNumber)
        val calledBefore = prefs.wasContactCalledBefore(normalized)
        if (!calledBefore && !userConfirmed) {
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "needs_confirmation")
                addProperty("target", resolvedName)
                addProperty("hint", "Ask the user to confirm calling $resolvedName before passing user_confirmed=true.")
            }
        }

        val hasCallPerm = PermissionProxyActivity.request(
            context,
            arrayOf(Manifest.permission.CALL_PHONE)
        )
        return try {
            val intent = if (hasCallPerm) {
                Intent(Intent.ACTION_CALL, Uri.parse("tel:$resolvedNumber"))
            } else {
                Intent(Intent.ACTION_DIAL, Uri.parse("tel:$resolvedNumber"))
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            if (hasCallPerm) {
                prefs.recordCalledContact(normalized)
            }
            JsonObject().apply {
                addProperty("ok", true)
                addProperty("contact", resolvedName)
                addProperty("mode", if (hasCallPerm) "calling" else "dialer_opened")
            }
        } catch (_: Exception) {
            err("call_failed", "Could not start the call.")
        }
    }

    private fun lookupContact(query: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val seenNames = HashSet<String>()
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("%$query%")
        context.contentResolver.query(uri, projection, selection, args, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext() && out.size < 5) {
                val n = cursor.getString(nameIdx)?.trim().orEmpty()
                val num = cursor.getString(numIdx)?.trim().orEmpty()
                if (n.isNotEmpty() && num.isNotEmpty() && seenNames.add(n.lowercase())) {
                    out.add(n to num)
                }
            }
        }
        return out
    }

    private fun normalizeNumber(number: String): String =
        number.filter { it.isDigit() }.takeLast(10)

    private fun err(code: String, hint: String): JsonObject = JsonObject().apply {
        addProperty("ok", false)
        addProperty("error", code)
        addProperty("hint", hint)
    }
}

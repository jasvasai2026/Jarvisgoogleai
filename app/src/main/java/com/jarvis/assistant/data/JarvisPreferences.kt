package com.jarvis.assistant.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Stores non-secret preferences in regular SharedPreferences and the Gemini API key
 * strictly inside EncryptedSharedPreferences backed by MasterKey AES256_GCM.
 */
class JarvisPreferences(context: Context) {

    private val appContext = context.applicationContext

    private val plainPrefs: SharedPreferences =
        appContext.getSharedPreferences(PLAIN_PREFS_NAME, Context.MODE_PRIVATE)

    private val securePrefs: SharedPreferences by lazy {
        createEncryptedPrefs(appContext)
    }

    private val _themeMode = MutableStateFlow(
        AppThemeMode.fromStorage(plainPrefs.getString(KEY_THEME, AppThemeMode.BLACK.storageValue))
    )
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private val _selectedVoice = MutableStateFlow(
        JarvisVoice.fromName(plainPrefs.getString(KEY_VOICE, JarvisVoice.DEFAULT.apiName))
            ?: JarvisVoice.DEFAULT
    )
    val selectedVoice: StateFlow<JarvisVoice> = _selectedVoice.asStateFlow()

    private val _wakeWordEnabled = MutableStateFlow(plainPrefs.getBoolean(KEY_WAKE_WORD, true))
    val wakeWordEnabled: StateFlow<Boolean> = _wakeWordEnabled.asStateFlow()

    private val _hasApiKey = MutableStateFlow(readApiKeySafe().isNotBlank())
    val hasApiKey: StateFlow<Boolean> = _hasApiKey.asStateFlow()

    private val _maskedApiKey = MutableStateFlow(maskKey(readApiKeySafe()))
    val maskedApiKey: StateFlow<String> = _maskedApiKey.asStateFlow()

    fun getApiKey(): String = readApiKeySafe()

    fun setApiKey(rawKey: String) {
        val cleaned = rawKey.trim()
        securePrefs.edit().putString(KEY_API_KEY, cleaned).apply()
        _hasApiKey.value = cleaned.isNotBlank()
        _maskedApiKey.value = maskKey(cleaned)
    }

    fun clearApiKey() {
        securePrefs.edit().remove(KEY_API_KEY).apply()
        _hasApiKey.value = false
        _maskedApiKey.value = NOT_SET_LABEL
    }

    fun setThemeMode(mode: AppThemeMode) {
        plainPrefs.edit().putString(KEY_THEME, mode.storageValue).apply()
        _themeMode.value = mode
    }

    fun setVoice(voice: JarvisVoice) {
        plainPrefs.edit().putString(KEY_VOICE, voice.apiName).apply()
        _selectedVoice.value = voice
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        plainPrefs.edit().putBoolean(KEY_WAKE_WORD, enabled).apply()
        _wakeWordEnabled.value = enabled
    }

    fun getUserName(): String = plainPrefs.getString(KEY_USER_NAME, "")?.trim().orEmpty()

    fun getLanguage(): String =
        plainPrefs.getString(KEY_LANGUAGE, "auto")?.trim().takeUnless { it.isNullOrEmpty() } ?: "auto"

    fun wasBatteryPromptShown(): Boolean = plainPrefs.getBoolean(KEY_BATTERY_PROMPT_SHOWN, false)

    fun markBatteryPromptShown() {
        plainPrefs.edit().putBoolean(KEY_BATTERY_PROMPT_SHOWN, true).apply()
    }

    fun wasContactCalledBefore(normalizedNumber: String): Boolean {
        if (normalizedNumber.isBlank()) return false
        val set = plainPrefs.getStringSet(KEY_CALLED_NUMBERS, emptySet()) ?: emptySet()
        return set.contains(normalizedNumber)
    }

    fun recordCalledContact(normalizedNumber: String) {
        if (normalizedNumber.isBlank()) return
        val current = (plainPrefs.getStringSet(KEY_CALLED_NUMBERS, emptySet()) ?: emptySet()).toMutableSet()
        current.add(normalizedNumber)
        plainPrefs.edit().putStringSet(KEY_CALLED_NUMBERS, current).apply()
    }

    private fun readApiKeySafe(): String =
        try {
            securePrefs.getString(KEY_API_KEY, "")?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }

    companion object {
        private const val PLAIN_PREFS_NAME = "jarvis_prefs"
        private const val SECURE_PREFS_NAME = "jarvis_secure_prefs"
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_VOICE = "selected_voice"
        private const val KEY_WAKE_WORD = "wake_word_enabled"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_BATTERY_PROMPT_SHOWN = "battery_prompt_shown"
        private const val KEY_CALLED_NUMBERS = "called_numbers"
        const val NOT_SET_LABEL = "not set"

        fun maskKey(key: String): String {
            if (key.isBlank()) return NOT_SET_LABEL
            val tail = if (key.length > 4) key.takeLast(4) else key
            return "........$tail"
        }

        private fun createEncryptedPrefs(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                SECURE_PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }
}

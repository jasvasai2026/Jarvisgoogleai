package com.jarvis.assistant.data

enum class AppThemeMode(val storageValue: String, val label: String) {
    BLACK("black", "black"),
    WHITE("white", "white");

    companion object {
        fun fromStorage(value: String?): AppThemeMode =
            entries.firstOrNull { it.storageValue == value } ?: BLACK
    }
}

enum class JarvisVoice(
    val apiName: String,
    val displayName: String,
    val isFemale: Boolean
) {
    AOEDE("Aoede", "aoede", true),
    CHARON("Charon", "charon", false),
    KORE("Kore", "kore", true),
    FENRIR("Fenrir", "fenrir", false),
    PUCK("Puck", "puck", false),
    LEDA("Leda", "leda", true),
    ORUS("Orus", "orus", false),
    ZEPHYR("Zephyr", "zephyr", true);

    companion object {
        val DEFAULT = KORE

        fun fromName(name: String?): JarvisVoice? {
            if (name.isNullOrBlank()) return null
            val trimmed = name.trim()
            return entries.firstOrNull {
                it.apiName.equals(trimmed, ignoreCase = true) ||
                    it.displayName.equals(trimmed, ignoreCase = true)
            }
        }
    }
}

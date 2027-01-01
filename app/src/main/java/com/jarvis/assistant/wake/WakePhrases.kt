package com.jarvis.assistant.wake

object WakePhrases {
    val ALL: Set<String> = setOf("hey jarvis", "ok jarvis", "jarvis")

    const val VOSK_GRAMMAR_JSON = """["hey jarvis","ok jarvis","jarvis","[unk]"]"""
}

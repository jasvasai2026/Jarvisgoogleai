package com.jarvis.assistant.tools

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/**
 * Declares all 16 Gemini Live functionDeclarations exactly as specified.
 */
object ToolDeclarations {

    fun buildAll(): JsonArray = JsonArray().apply {
        // Screen tools
        add(fn("inspect_screen", "Capture the current screen elements as a numbered list.", obj()))
        add(
            fn(
                "tap",
                "Tap a screen element by its exact number and label from the latest inspect_screen result.",
                obj(
                    "number" to prop("integer", "Element number from latest list."),
                    "label" to prop("string", "Exact element label from latest list."),
                    "mode" to prop("string", "tap or long_press (default tap)."),
                    "user_confirmed" to prop("boolean", "True only after the user explicitly confirmed a risky action.")
                ),
                required = listOf("number", "label")
            )
        )
        add(
            fn(
                "type_text",
                "Type text into an editable field by its exact number and label.",
                obj(
                    "number" to prop("integer", "Element number from latest list."),
                    "label" to prop("string", "Exact element label from latest list."),
                    "text" to prop("string", "Text to enter."),
                    "submit" to prop("boolean", "Press enter/search after typing."),
                    "clear_first" to prop("boolean", "Clear existing text before typing.")
                ),
                required = listOf("number", "label", "text")
            )
        )
        add(
            fn(
                "scroll",
                "Scroll the active screen.",
                obj(
                    "direction" to prop("string", "down, up, left, or right."),
                    "amount" to prop("string", "small, medium, or large.")
                ),
                required = listOf("direction")
            )
        )
        add(
            fn(
                "press_key",
                "Press a system navigation key.",
                obj("key" to prop("string", "back, home, recents, or notifications.")),
                required = listOf("key")
            )
        )
        add(
            fn(
                "wait",
                "Wait briefly for a loading screen to settle and return the updated screen.",
                obj("ms" to prop("integer", "Milliseconds to wait (100..2500)."))
            )
        )

        // Direct tools
        add(
            fn(
                "open_app",
                "Open an installed app by name.",
                obj("app_name" to prop("string", "Display name of the app.")),
                required = listOf("app_name")
            )
        )
        add(
            fn(
                "open_url",
                "Open an http or https URL directly.",
                obj("url" to prop("string", "Full URL to open.")),
                required = listOf("url")
            )
        )
        add(
            fn(
                "media_control",
                "Control media playback without opening the app.",
                obj("action" to prop("string", "play, pause, toggle, next, previous, or stop.")),
                required = listOf("action")
            )
        )
        add(
            fn(
                "set_volume",
                "Set or adjust media volume.",
                obj(
                    "percent" to prop("integer", "Target volume percentage 0..100."),
                    "direction" to prop("string", "up, down, or mute.")
                )
            )
        )
        add(
            fn(
                "set_flashlight",
                "Turn the device flashlight on or off.",
                obj("on" to prop("boolean", "True for on, false for off.")),
                required = listOf("on")
            )
        )
        add(
            fn(
                "set_alarm",
                "Set an alarm.",
                obj(
                    "hour" to prop("integer", "Hour 0..23."),
                    "minute" to prop("integer", "Minute 0..59."),
                    "label" to prop("string", "Optional alarm label.")
                ),
                required = listOf("hour", "minute")
            )
        )
        add(
            fn(
                "set_timer",
                "Set a countdown timer.",
                obj(
                    "seconds" to prop("integer", "Duration in seconds."),
                    "label" to prop("string", "Optional timer label.")
                ),
                required = listOf("seconds")
            )
        )
        add(
            fn(
                "call_contact",
                "Call a contact by name or phone number.",
                obj(
                    "name" to prop("string", "Contact name or number."),
                    "user_confirmed" to prop("boolean", "True only after the user confirmed calling an uncalled number.")
                ),
                required = listOf("name")
            )
        )
        add(
            fn(
                "set_voice",
                "Switch Jarvis's voice to one of Aoede, Charon, Kore, Fenrir, Puck, Leda, Orus, Zephyr.",
                obj("name" to prop("string", "Voice name.")),
                required = listOf("name")
            )
        )
        add(
            fn(
                "task_done",
                "Mark the current multi-step task complete with a short summary.",
                obj("summary" to prop("string", "Short summary of the verified outcome.")),
                required = listOf("summary")
            )
        )
    }

    private fun fn(
        name: String,
        description: String,
        properties: JsonObject,
        required: List<String> = emptyList()
    ): JsonObject = JsonObject().apply {
        addProperty("name", name)
        addProperty("description", description)
        val params = JsonObject().apply {
            addProperty("type", "OBJECT")
            add("properties", properties)
            if (required.isNotEmpty()) {
                val reqArr = JsonArray()
                required.forEach { reqArr.add(it) }
                add("required", reqArr)
            }
        }
        add("parameters", params)
    }

    private fun obj(vararg pairs: Pair<String, JsonObject>): JsonObject = JsonObject().apply {
        pairs.forEach { (k, v) -> add(k, v) }
    }

    private fun prop(type: String, description: String): JsonObject = JsonObject().apply {
        addProperty("type", type.uppercase())
        addProperty("description", description)
    }
}

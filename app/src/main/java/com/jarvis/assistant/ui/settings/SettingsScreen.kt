package com.jarvis.assistant.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.data.AppThemeMode
import com.jarvis.assistant.data.JarvisVoice
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun SettingsScreen(
    maskedApiKey: String,
    selectedVoice: JarvisVoice,
    wakeWordEnabled: Boolean,
    themeMode: AppThemeMode,
    accessibilityEnabled: Boolean,
    onOpenApiKey: () -> Unit,
    onOpenVoicePicker: () -> Unit,
    onToggleWakeWord: () -> Unit,
    onToggleTheme: () -> Unit,
    onOpenPhoneControl: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
    ) {
        SettingsTopBar(title = "settings", onBack = onBack)

        SettingsRow(
            label = "api key",
            value = maskedApiKey,
            onClick = onOpenApiKey,
            testTag = "settings_row_api_key"
        )
        HairlineDivider(modifier = Modifier.padding(horizontal = 24.dp))

        SettingsRow(
            label = "voice",
            value = selectedVoice.displayName,
            onClick = onOpenVoicePicker,
            testTag = "settings_row_voice"
        )
        HairlineDivider(modifier = Modifier.padding(horizontal = 24.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 72.dp)
                .clickable(role = Role.Switch, onClick = onToggleWakeWord)
                .padding(horizontal = 24.dp)
                .testTag("settings_row_wake_word"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "wake word",
                style = MaterialTheme.typography.bodyLarge,
                color = palette.foreground
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = if (wakeWordEnabled) "on" else "off",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.secondary
                )
                MonochromeSwitch(
                    checked = wakeWordEnabled,
                    onToggle = onToggleWakeWord,
                    testTag = "wake_word_switch"
                )
            }
        }
        HairlineDivider(modifier = Modifier.padding(horizontal = 24.dp))

        SettingsRow(
            label = "theme",
            value = themeMode.label,
            onClick = onToggleTheme,
            testTag = "settings_row_theme"
        )
        HairlineDivider(modifier = Modifier.padding(horizontal = 24.dp))

        SettingsRow(
            label = "phone control",
            value = if (accessibilityEnabled) "on" else "off",
            onClick = onOpenPhoneControl,
            testTag = "settings_row_phone_control"
        )
        HairlineDivider(modifier = Modifier.padding(horizontal = 24.dp))
    }
}

@Composable
private fun SettingsRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    testTag: String
) {
    val palette = LocalJarvisPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = palette.foreground
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = palette.secondary
        )
    }
}

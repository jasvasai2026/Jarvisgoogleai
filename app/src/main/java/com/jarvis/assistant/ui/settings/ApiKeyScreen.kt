package com.jarvis.assistant.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun ApiKeyScreen(
    initialKey: String,
    testStatus: String?,
    isTesting: Boolean,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    onTest: (String) -> Unit,
    onCancel: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val clipboard = LocalClipboardManager.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    var text by remember(initialKey) { mutableStateOf(initialKey) }

    BackHandler(onBack = onCancel)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
    ) {
        SettingsTopBar(title = "api key", onBack = onCancel, backTestTag = "api_key_back_button")

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp)
        ) {
            Text(
                text = "stored only on this device in encrypted storage",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.secondary
            )
            Spacer(modifier = Modifier.height(24.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(onePx, palette.hairline)
                    .padding(horizontal = 16.dp, vertical = 18.dp)
            ) {
                if (text.isEmpty()) {
                    Text(
                        text = "paste gemini api key",
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.secondary
                    )
                }
                BasicTextField(
                    value = text,
                    onValueChange = { text = it.trim() },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.foreground),
                    cursorBrush = SolidColor(palette.foreground),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("api_key_input")
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MonochromeTextAction(
                    label = "paste",
                    onClick = {
                        val pasted = clipboard.getText()?.text?.trim().orEmpty()
                        if (pasted.isNotEmpty()) text = pasted
                    },
                    testTag = "api_key_paste_button"
                )
                MonochromeTextAction(
                    label = "clear",
                    onClick = {
                        text = ""
                        onClear()
                    },
                    testTag = "api_key_clear_button"
                )
                MonochromeTextAction(
                    label = if (isTesting) "testing" else "test",
                    enabled = !isTesting && text.isNotBlank(),
                    onClick = { onTest(text) },
                    testTag = "api_key_test_button"
                )
            }

            if (!testStatus.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = testStatus,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (testStatus == "ok") palette.foreground else palette.secondary,
                    modifier = Modifier.testTag("api_key_test_status")
                )
            }

            Spacer(modifier = Modifier.height(36.dp))
            HairlineDivider()
            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MonochromeTextAction(
                    label = "cancel",
                    onClick = onCancel,
                    testTag = "api_key_cancel_button"
                )
                MonochromeTextAction(
                    label = "save",
                    emphasized = true,
                    onClick = { onSave(text.trim()) },
                    testTag = "api_key_save_button"
                )
            }
        }
    }
}

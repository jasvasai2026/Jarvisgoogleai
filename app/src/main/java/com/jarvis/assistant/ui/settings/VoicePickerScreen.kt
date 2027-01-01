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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.data.JarvisVoice
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun VoicePickerScreen(
    selectedVoice: JarvisVoice,
    previewingVoice: JarvisVoice?,
    previewError: String?,
    onSelectVoice: (JarvisVoice) -> Unit,
    onPreviewVoice: (JarvisVoice) -> Unit,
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
        SettingsTopBar(title = "voice", onBack = onBack, backTestTag = "voice_back_button")

        if (!previewError.isNullOrBlank()) {
            Text(
                text = previewError,
                style = MaterialTheme.typography.labelSmall,
                color = palette.secondary,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
            )
            HairlineDivider(modifier = Modifier.padding(horizontal = 24.dp))
        }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(JarvisVoice.entries, key = { it.apiName }) { voice ->
                val isSelected = voice == selectedVoice
                val isPlaying = voice == previewingVoice
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp)
                        .clickable(role = Role.Button) { onSelectVoice(voice) }
                        .padding(horizontal = 24.dp)
                        .testTag("voice_row_${voice.displayName}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = voice.displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (isSelected) palette.foreground else palette.secondary
                        )
                        if (isSelected) {
                            Text(
                                text = "selected",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondary
                            )
                        }
                    }

                    MonochromeTextAction(
                        label = if (isPlaying) "playing" else "play",
                        emphasized = isPlaying,
                        onClick = { onPreviewVoice(voice) },
                        testTag = "voice_play_${voice.displayName}"
                    )
                }
                HairlineDivider(modifier = Modifier.padding(horizontal = 24.dp))
            }
        }
    }
}

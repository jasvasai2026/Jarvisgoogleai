package com.jarvis.assistant.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.ui.orb.JarvisOrb
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    orbState: OrbState,
    audioLevel: Float,
    hasApiKey: Boolean,
    transientError: String?,
    onOrbTap: () -> Unit,
    onOpenSettings: () -> Unit,
    showBatteryPrompt: Boolean,
    onAllowBatteryExemption: () -> Unit,
    onDismissBatteryPrompt: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }

    var debugVisible by remember { mutableStateOf(false) }
    var debugState by remember { mutableStateOf(OrbState.STANDBY) }
    var debugAudio by remember { mutableFloatStateOf(0f) }
    var debugPulse by remember { mutableStateOf(true) }

    val effectiveState = if (debugVisible) debugState else orbState
    val effectiveAudio = if (debugVisible) debugAudio else audioLevel

    val statusText = when {
        !transientError.isNullOrBlank() -> transientError
        !hasApiKey && effectiveState == OrbState.STANDBY -> "add your api key in settings"
        else -> effectiveState.label
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
    ) {
        // Plain text "settings" link top-right (word only, no gear icon)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 16.dp)
                .heightIn(min = 48.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClick = onOpenSettings
                )
                .padding(horizontal = 8.dp)
                .testTag("home_settings_link"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "settings",
                style = MaterialTheme.typography.labelMedium,
                color = palette.secondary
            )
        }

        // Centered 3D Fibonacci orb + one monospace status line
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val orbSize = minOf(maxWidth, 320.dp)
                JarvisOrb(
                    state = effectiveState,
                    audioLevel = effectiveAudio,
                    pulseEnabled = debugPulse,
                    modifier = Modifier
                        .size(orbSize)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                            onClick = onOrbTap
                        )
                        .testTag("jarvis_orb")
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                        onLongClick = { debugVisible = !debugVisible }
                    )
                    .padding(horizontal = 12.dp)
                    .testTag("home_status_line"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (!transientError.isNullOrBlank()) palette.foreground else palette.secondary,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Hidden debug row toggled by long-pressing the status line
        if (debugVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .padding(horizontal = 24.dp, vertical = 16.dp)
                    .border(onePx, palette.hairline)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("home_debug_row"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OrbState.entries.forEach { st ->
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clickable(role = Role.Button) { debugState = st }
                                .padding(horizontal = 4.dp)
                                .testTag("debug_state_${st.label}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = st.label.take(4),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (debugState == st) palette.foreground else palette.secondary
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button) { debugPulse = !debugPulse }
                            .padding(horizontal = 4.dp)
                            .testTag("debug_pulse_toggle"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (debugPulse) "pulse:on" else "pulse:off",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.foreground
                        )
                    }
                }
                Slider(
                    value = debugAudio,
                    onValueChange = { debugAudio = it },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = palette.foreground,
                        activeTrackColor = palette.foreground,
                        inactiveTrackColor = palette.hairline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("debug_audio_slider")
                )
            }
        }

        // One-time monochrome battery optimization prompt
        if (showBatteryPrompt && !debugVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .background(palette.background)
                    .padding(horizontal = 24.dp, vertical = 20.dp)
                    .border(onePx, palette.hairline)
                    .padding(16.dp)
                    .testTag("battery_prompt"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "allow background wake word by turning off battery optimization for jarvis.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.foreground
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button, onClick = onDismissBatteryPrompt)
                            .padding(horizontal = 4.dp)
                            .testTag("battery_dismiss_button"),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = "later",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.secondary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(role = Role.Button, onClick = onAllowBatteryExemption)
                            .padding(horizontal = 4.dp)
                            .testTag("battery_allow_button"),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Text(
                            text = "allow",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.foreground
                        )
                    }
                }
            }
        }
    }
}

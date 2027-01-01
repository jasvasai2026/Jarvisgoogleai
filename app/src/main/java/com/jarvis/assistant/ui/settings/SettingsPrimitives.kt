package com.jarvis.assistant.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(onePx)
            .background(palette.hairline)
    )
}

@Composable
fun SettingsTopBar(
    title: String,
    onBack: () -> Unit,
    backTestTag: String = "settings_back_button"
) {
    val palette = LocalJarvisPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = palette.foreground
        )
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onBack)
                .padding(horizontal = 8.dp)
                .testTag(backTestTag),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "back",
                style = MaterialTheme.typography.labelMedium,
                color = palette.secondary
            )
        }
    }
    HairlineDivider()
}

@Composable
fun MonochromeTextAction(
    label: String,
    onClick: () -> Unit,
    testTag: String,
    enabled: Boolean = true,
    emphasized: Boolean = false,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val color = when {
        !enabled -> palette.secondary.copy(alpha = 0.45f)
        emphasized -> palette.foreground
        else -> palette.secondary
    }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp)
            .testTag(testTag),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = color
        )
    }
}

@Composable
fun MonochromeSwitch(
    checked: Boolean,
    onToggle: () -> Unit,
    testTag: String
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    val trackColor = if (checked) palette.foreground else palette.background
    val thumbColor = if (checked) palette.background else palette.secondary
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Switch, onClick = onToggle)
            .testTag(testTag),
        contentAlignment = Alignment.CenterEnd
    ) {
        Box(
            modifier = Modifier
                .width(42.dp)
                .height(22.dp)
                .background(trackColor)
                .border(onePx, if (checked) palette.foreground else palette.hairline)
                .padding(3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .width(16.dp)
                    .height(16.dp)
                    .background(thumbColor)
            )
        }
    }
}

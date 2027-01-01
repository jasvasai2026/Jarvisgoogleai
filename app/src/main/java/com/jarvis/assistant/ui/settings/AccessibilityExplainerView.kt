package com.jarvis.assistant.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun AccessibilityExplainerView(
    isEnabled: Boolean,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val context = LocalContext.current
    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
    ) {
        SettingsTopBar(
            title = "phone control",
            onBack = onBack,
            backTestTag = "accessibility_back_button"
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Text(
                text = if (isEnabled) "phone control is on." else "phone control is off.",
                style = MaterialTheme.typography.bodyLarge,
                color = palette.foreground
            )

            Text(
                text = "Jarvis uses Android Accessibility only when you ask for help inside another app. Banking, payment, wallet, authenticator, and password apps are blocked in code.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.secondary
            )

            Text(
                text = "On Android 13 or newer with a sideloaded APK: open App info, tap the three dots in the top-right corner, and choose Allow restricted settings. Then return here and open Accessibility to turn Jarvis on.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.secondary
            )

            Spacer(modifier = Modifier.height(12.dp))
            HairlineDivider()

            MonochromeTextAction(
                label = "app info",
                emphasized = true,
                onClick = {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                },
                testTag = "open_app_info_button"
            )
            HairlineDivider()

            MonochromeTextAction(
                label = "open accessibility",
                emphasized = true,
                onClick = {
                    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                },
                testTag = "open_accessibility_button"
            )
            HairlineDivider()
        }
    }
}

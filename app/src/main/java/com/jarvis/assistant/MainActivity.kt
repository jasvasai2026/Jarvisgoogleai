package com.jarvis.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.assistant.data.AppThemeMode
import com.jarvis.assistant.ui.home.HomeScreen
import com.jarvis.assistant.ui.settings.AccessibilityExplainerView
import com.jarvis.assistant.ui.settings.ApiKeyScreen
import com.jarvis.assistant.ui.settings.SettingsScreen
import com.jarvis.assistant.ui.settings.VoicePickerScreen
import com.jarvis.assistant.ui.theme.JarvisTheme

private sealed interface JarvisRoute {
    data object Home : JarvisRoute
    data object Settings : JarvisRoute
    data object ApiKey : JarvisRoute
    data object VoicePicker : JarvisRoute
    data object PhoneControl : JarvisRoute
}

class MainActivity : ComponentActivity() {

    private lateinit var controller: JarvisController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = JarvisController.get(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK)
        )

        setContent {
            val themeMode by controller.prefs.themeMode.collectAsStateWithLifecycle()
            val isDark = themeMode == AppThemeMode.BLACK

            SideEffect {
                if (isDark) {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
                        navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK)
                    )
                } else {
                    enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.light(
                            android.graphics.Color.WHITE,
                            android.graphics.Color.WHITE
                        ),
                        navigationBarStyle = SystemBarStyle.light(
                            android.graphics.Color.WHITE,
                            android.graphics.Color.WHITE
                        )
                    )
                }
            }

            JarvisTheme(darkTheme = isDark) {
                JarvisApp(
                    controller = controller,
                    isBatteryOptimized = { isIgnoringBatteryOptimizations().not() },
                    requestBatteryExemption = { openBatteryExemption() }
                )
            }
        }
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    @SuppressLint("BatteryLife")
    private fun openBatteryExemption() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }
}

@Composable
private fun JarvisApp(
    controller: JarvisController,
    isBatteryOptimized: () -> Boolean,
    requestBatteryExemption: () -> Unit
) {
    val orbState by controller.orbState.collectAsStateWithLifecycle()
    val audioLevel by controller.audioLevel.collectAsStateWithLifecycle()
    val hasApiKey by controller.prefs.hasApiKey.collectAsStateWithLifecycle()
    val maskedApiKey by controller.prefs.maskedApiKey.collectAsStateWithLifecycle()
    val selectedVoice by controller.prefs.selectedVoice.collectAsStateWithLifecycle()
    val wakeWordEnabled by controller.prefs.wakeWordEnabled.collectAsStateWithLifecycle()
    val themeMode by controller.prefs.themeMode.collectAsStateWithLifecycle()
    val accessibilityEnabled by controller.accessibilityEnabled.collectAsStateWithLifecycle()
    val transientError by controller.transientError.collectAsStateWithLifecycle()
    val keyTestStatus by controller.keyTestStatus.collectAsStateWithLifecycle()
    val isTestingKey by controller.isTestingKey.collectAsStateWithLifecycle()
    val previewingVoice by controller.previewingVoice.collectAsStateWithLifecycle()
    val previewError by controller.previewError.collectAsStateWithLifecycle()

    var route by remember { mutableStateOf<JarvisRoute>(JarvisRoute.Home) }
    var showBatteryPrompt by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                controller.refreshAccessibilityStatus()
                controller.startForegroundIfNeeded()
                controller.ensureWakeLoopState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (micGranted) {
            controller.startForegroundIfNeeded()
            controller.ensureWakeLoopState()
        }
    }

    LaunchedEffect(hasApiKey, wakeWordEnabled) {
        val toRequest = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (toRequest.isNotEmpty()) {
            permissionLauncher.launch(toRequest.toTypedArray())
        } else {
            controller.startForegroundIfNeeded()
            controller.ensureWakeLoopState()
        }

        if (hasApiKey && wakeWordEnabled && !controller.prefs.wasBatteryPromptShown() && isBatteryOptimized()) {
            showBatteryPrompt = true
        }
    }

    AnimatedContent(
        targetState = route,
        transitionSpec = {
            fadeIn(animationSpec = tween(durationMillis = 220)) togetherWith
                fadeOut(animationSpec = tween(durationMillis = 180))
        },
        label = "jarvis_screen_fade"
    ) { current ->
        when (current) {
            JarvisRoute.Home -> HomeScreen(
                orbState = orbState,
                audioLevel = audioLevel,
                hasApiKey = hasApiKey,
                transientError = transientError,
                onOrbTap = { controller.toggleSessionFromOrbTap() },
                onOpenSettings = { route = JarvisRoute.Settings },
                showBatteryPrompt = showBatteryPrompt,
                onAllowBatteryExemption = {
                    controller.prefs.markBatteryPromptShown()
                    showBatteryPrompt = false
                    requestBatteryExemption()
                },
                onDismissBatteryPrompt = {
                    controller.prefs.markBatteryPromptShown()
                    showBatteryPrompt = false
                }
            )

            JarvisRoute.Settings -> SettingsScreen(
                maskedApiKey = maskedApiKey,
                selectedVoice = selectedVoice,
                wakeWordEnabled = wakeWordEnabled,
                themeMode = themeMode,
                accessibilityEnabled = accessibilityEnabled,
                onOpenApiKey = {
                    controller.resetKeyTestStatus()
                    route = JarvisRoute.ApiKey
                },
                onOpenVoicePicker = { route = JarvisRoute.VoicePicker },
                onToggleWakeWord = { controller.toggleWakeWord() },
                onToggleTheme = { controller.toggleTheme() },
                onOpenPhoneControl = {
                    controller.refreshAccessibilityStatus()
                    route = JarvisRoute.PhoneControl
                },
                onBack = { route = JarvisRoute.Home }
            )

            JarvisRoute.ApiKey -> ApiKeyScreen(
                initialKey = controller.prefs.getApiKey(),
                testStatus = keyTestStatus,
                isTesting = isTestingKey,
                onSave = { key ->
                    controller.saveApiKey(key)
                    route = JarvisRoute.Settings
                },
                onClear = { controller.clearApiKey() },
                onTest = { key -> controller.testApiKey(key) },
                onCancel = {
                    controller.resetKeyTestStatus()
                    route = JarvisRoute.Settings
                }
            )

            JarvisRoute.VoicePicker -> VoicePickerScreen(
                selectedVoice = selectedVoice,
                previewingVoice = previewingVoice,
                previewError = previewError,
                onSelectVoice = { controller.selectVoice(it) },
                onPreviewVoice = { controller.previewVoice(it) },
                onBack = {
                    controller.stopPreview()
                    route = JarvisRoute.Settings
                }
            )

            JarvisRoute.PhoneControl -> AccessibilityExplainerView(
                isEnabled = accessibilityEnabled,
                onBack = { route = JarvisRoute.Settings }
            )
        }
    }
}

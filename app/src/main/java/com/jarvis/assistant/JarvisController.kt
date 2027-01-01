package com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.jarvis.assistant.data.AppThemeMode
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.JarvisVoice
import com.jarvis.assistant.live.ApiKeyTester
import com.jarvis.assistant.live.LiveVoiceSession
import com.jarvis.assistant.live.VoicePreviewPlayer
import com.jarvis.assistant.service.JarvisAccessibilityService
import com.jarvis.assistant.service.JarvisForegroundService
import com.jarvis.assistant.tools.PromptBuilder
import com.jarvis.assistant.tools.ToolDeclarations
import com.jarvis.assistant.tools.ToolDispatcher
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.wake.WakeWordEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * Single mic owner coordinator for Jarvis.
 * Serializes all transitions between WakeWordEngine, LiveVoiceSession, and VoicePreviewPlayer.
 */
class JarvisController private constructor(context: Context) {

    private val appContext = context.applicationContext
    val prefs = JarvisPreferences(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val micLock = Any()

    private val _orbState = MutableStateFlow(OrbState.STANDBY)
    val orbState: StateFlow<OrbState> = _orbState.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _transientError = MutableStateFlow<String?>(null)
    val transientError: StateFlow<String?> = _transientError.asStateFlow()

    private val _accessibilityEnabled = MutableStateFlow(JarvisAccessibilityService.isEnabled(appContext))
    val accessibilityEnabled: StateFlow<Boolean> = _accessibilityEnabled.asStateFlow()

    private val _keyTestStatus = MutableStateFlow<String?>(null)
    val keyTestStatus: StateFlow<String?> = _keyTestStatus.asStateFlow()

    private val _isTestingKey = MutableStateFlow(false)
    val isTestingKey: StateFlow<Boolean> = _isTestingKey.asStateFlow()

    private val _previewingVoice = MutableStateFlow<JarvisVoice?>(null)
    val previewingVoice: StateFlow<JarvisVoice?> = _previewingVoice.asStateFlow()

    private val _previewError = MutableStateFlow<String?>(null)
    val previewError: StateFlow<String?> = _previewError.asStateFlow()

    private var errorJob: Job? = null
    private var serviceRef: WeakReference<JarvisForegroundService>? = null

    private val toolDispatcher = ToolDispatcher(appContext, prefs) { working ->
        serviceRef?.get()?.updateNotification(isWorking = working)
    }

    private var wakeEngine: WakeWordEngine? = null
    private var activeSession: LiveVoiceSession? = null
    private var previewPlayer: VoicePreviewPlayer? = null

    private val functionDeclarations by lazy { ToolDeclarations.buildAll() }

    fun attachService(service: JarvisForegroundService) {
        serviceRef = WeakReference(service)
    }

    fun detachService(service: JarvisForegroundService) {
        if (serviceRef?.get() === service) {
            serviceRef = null
        }
    }

    fun refreshAccessibilityStatus() {
        _accessibilityEnabled.value = JarvisAccessibilityService.isEnabled(appContext)
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun ensureWakeLoopState() {
        if (!hasMicPermission()) return
        if (!prefs.wakeWordEnabled.value || !prefs.hasApiKey.value) {
            stopWakeWordSync()
            return
        }
        synchronized(micLock) {
            if (activeSession != null || previewPlayer != null) return
            if (wakeEngine == null) {
                val engine = WakeWordEngine(
                    context = appContext,
                    onWakeDetected = { _ -> onWakeHit() },
                    onError = { msg -> showTransientError(msg) }
                )
                wakeEngine = engine
                Thread({
                    if (!engine.start()) {
                        synchronized(micLock) {
                            if (wakeEngine === engine) wakeEngine = null
                        }
                    }
                }, "jarvis-wake-start").start()
            }
        }
    }

    fun startForegroundIfNeeded() {
        if (hasMicPermission() && prefs.wakeWordEnabled.value && prefs.hasApiKey.value) {
            try {
                JarvisForegroundService.start(appContext)
            } catch (_: Exception) {
            }
        } else if (!prefs.wakeWordEnabled.value) {
            JarvisForegroundService.shutdown(appContext)
        }
    }

    fun toggleSessionFromOrbTap() {
        if (activeSession != null) {
            endLiveSession()
            return
        }
        if (!prefs.hasApiKey.value) {
            showTransientError("add your api key in settings")
            return
        }
        if (!hasMicPermission()) {
            showTransientError("microphone permission required")
            return
        }
        startLiveSession()
    }

    private fun onWakeHit() {
        if (!prefs.hasApiKey.value) {
            showTransientError("add your api key in settings")
            ensureWakeLoopState()
            return
        }
        startLiveSession()
    }

    private fun startLiveSession() {
        Thread({
            // Stop wake engine synchronously BEFORE starting LiveVoiceSession (one mic owner).
            stopWakeWordSync()
            stopPreviewSync()

            val apiKey = prefs.getApiKey()
            if (apiKey.isBlank()) {
                showTransientError("add your api key in settings")
                return@Thread
            }

            toolDispatcher.resetTaskBudget()
            val session = LiveVoiceSession(
                context = appContext,
                apiKey = apiKey,
                initialVoice = prefs.selectedVoice.value,
                systemPromptProvider = {
                    PromptBuilder.build(
                        userName = prefs.getUserName(),
                        language = prefs.getLanguage()
                    )
                },
                functionDeclarations = functionDeclarations,
                onToolCall = { name, args -> toolDispatcher.dispatch(name, args) },
                onVoiceSwitchRequested = { voice -> prefs.setVoice(voice) },
                onCancelRequested = { cancelActiveTask() },
                onOrbState = { state -> _orbState.value = state },
                onAudioLevel = { level -> _audioLevel.value = level },
                onError = { msg -> showTransientError(msg) },
                onSessionEnded = {
                    synchronized(micLock) {
                        activeSession = null
                    }
                    toolDispatcher.resetTaskBudget()
                    _orbState.value = OrbState.STANDBY
                    _audioLevel.value = 0f
                    ensureWakeLoopState()
                }
            )
            synchronized(micLock) {
                activeSession = session
            }
            session.start()
        }, "jarvis-session-start").start()
    }

    fun endLiveSession() {
        val session = synchronized(micLock) {
            val s = activeSession
            activeSession = null
            s
        }
        session?.stop()
    }

    fun cancelActiveTask() {
        toolDispatcher.requestCancel()
    }

    fun onForegroundServiceStopped() {
        stopWakeWordSync()
    }

    fun saveApiKey(key: String) {
        prefs.setApiKey(key)
        _keyTestStatus.value = null
        startForegroundIfNeeded()
        ensureWakeLoopState()
    }

    fun clearApiKey() {
        prefs.clearApiKey()
        _keyTestStatus.value = null
        endLiveSession()
        stopWakeWordSync()
        JarvisForegroundService.shutdown(appContext)
    }

    fun resetKeyTestStatus() {
        _keyTestStatus.value = null
    }

    fun testApiKey(candidateKey: String) {
        if (_isTestingKey.value) return
        _isTestingKey.value = true
        _keyTestStatus.value = null
        scope.launch {
            val result = ApiKeyTester.testKey(candidateKey, prefs.selectedVoice.value.apiName)
            _keyTestStatus.value = result
            _isTestingKey.value = false
        }
    }

    fun selectVoice(voice: JarvisVoice) {
        prefs.setVoice(voice)
    }

    fun previewVoice(voice: JarvisVoice) {
        prefs.setVoice(voice)
        _previewError.value = null
        val apiKey = prefs.getApiKey()
        if (apiKey.isBlank()) {
            _previewError.value = "add your api key first"
            return
        }

        Thread({
            endLiveSession()
            stopWakeWordSync()
            stopPreviewSync()

            _previewingVoice.value = voice
            val player = VoicePreviewPlayer(appContext) { err ->
                synchronized(micLock) {
                    previewPlayer = null
                }
                _previewingVoice.value = null
                if (!err.isNullOrBlank()) {
                    _previewError.value = err
                }
                ensureWakeLoopState()
            }
            synchronized(micLock) {
                previewPlayer = player
            }
            player.play(apiKey, voice)
        }, "jarvis-voice-preview").start()
    }

    fun stopPreview() {
        Thread({
            stopPreviewSync()
            ensureWakeLoopState()
        }, "jarvis-preview-stop").start()
    }

    fun toggleWakeWord() {
        val next = !prefs.wakeWordEnabled.value
        prefs.setWakeWordEnabled(next)
        if (next) {
            startForegroundIfNeeded()
            ensureWakeLoopState()
        } else {
            stopWakeWordSync()
            JarvisForegroundService.shutdown(appContext)
        }
    }

    fun toggleTheme() {
        val next = if (prefs.themeMode.value == AppThemeMode.BLACK) {
            AppThemeMode.WHITE
        } else {
            AppThemeMode.BLACK
        }
        prefs.setThemeMode(next)
    }

    fun showTransientError(message: String) {
        errorJob?.cancel()
        _transientError.value = message.lowercase()
        errorJob = scope.launch {
            delay(4_500L)
            _transientError.value = null
        }
    }

    private fun stopWakeWordSync() {
        val engine = synchronized(micLock) {
            val e = wakeEngine
            wakeEngine = null
            e
        }
        engine?.stop()
    }

    private fun stopPreviewSync() {
        val player = synchronized(micLock) {
            val p = previewPlayer
            previewPlayer = null
            p
        }
        player?.stop()
        _previewingVoice.value = null
    }

    companion object {
        @Volatile
        private var instance: JarvisController? = null

        fun get(context: Context): JarvisController =
            instance ?: synchronized(this) {
                instance ?: JarvisController(context.applicationContext).also { instance = it }
            }
    }
}

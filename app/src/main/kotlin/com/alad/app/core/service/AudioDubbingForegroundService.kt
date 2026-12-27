package com.alad.app.core.service

import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ResultReceiver
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.alad.app.MainActivity
import com.alad.app.R
import com.alad.app.core.audio.AudioCaptureManager
import com.alad.app.core.audio.AudioPlayerManager
import com.alad.app.core.audio.AudioUtils
import com.alad.app.core.audio.GtcrnNoiseSuppressor
import com.alad.app.core.audio.S2sWebSocketSink
import com.alad.app.core.config.AppConstants
import com.alad.app.core.diagnostics.GlobalDiagnosticBuffer
import com.alad.app.core.locale.LocaleHelper
import com.alad.app.core.model.ConnectionState
import com.alad.app.core.model.ErrorCategory
import com.alad.app.core.network.ALADWebSocketManager
import com.alad.app.data.repository.DailyStatsRepository
import com.alad.app.data.repository.DubbingSessionRepository
import com.alad.app.data.repository.UserPreferencesRepository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class AudioDubbingForegroundService : Service() {

    companion object {
        private const val NOTIFICATION_ID = 101

        const val ACTION_START = "ACTION_START"
        const val ACTION_STOP = "ACTION_STOP"
        const val ACTION_TOGGLE_MUTE = "ACTION_TOGGLE_MUTE"
        const val EXTRA_RESULT_CODE = "EXTRA_RESULT_CODE"
        const val EXTRA_RESULT_DATA = "EXTRA_RESULT_DATA"
        const val EXTRA_STARTED_RECEIVER = "EXTRA_STARTED_RECEIVER"
        private const val TAG = "DubbingService"

        /**
         * Pure decision seam for stopSelfResult(latestDeliveredStartId) safety:
         * stops ONLY if no newer ACTION_START superseded this stop request, and always passes
         * latestDeliveredStartId so Android stops even when ACTION_STOP incremented lastStartId.
         */
        internal fun resolveStopStartIdToUse(
            requestStartId: Int,
            activeSessionStartId: Int,
            isStartPendingOrActiveOnMain: Boolean,
            latestDeliveredStartId: Int
        ): Int? {
            val canStop = if (requestStartId > 0) {
                activeSessionStartId == requestStartId
            } else {
                activeSessionStartId == 0 && !isStartPendingOrActiveOnMain
            }
            if (!canStop) return null
            return latestDeliveredStartId
        }
    }

    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Unhandled exception in serviceScope", throwable)
    }

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + coroutineExceptionHandler)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var preferencesRepository: UserPreferencesRepository
    private lateinit var sessionActor: SessionCommandActor
    private lateinit var capsuleCoalescer: LiveCapsuleCoalescer

    private val projectionLock = Any()
    @Volatile private var mediaProjection: MediaProjection? = null
    @Volatile private var projectionCallback: MediaProjection.Callback? = null
    private var mediaProjectionStartId: Int = 0

    private val audioCaptureRef = AtomicReference<AudioCaptureManager?>(null)
    private val audioPlayerRef = AtomicReference<AudioPlayerManager?>(null)
    private val gtcrnSuppressorRef = AtomicReference<GtcrnNoiseSuppressor?>(null)
    private val settingsObservationRef = AtomicReference<Job?>(null)

    private var okHttpClient: OkHttpClient? = null
    private var webSocketManager: ALADWebSocketManager? = null

    // Main-thread session tracking to serialize duplicate ACTION_START, ACTION_STOP, and rapid Start->Stop->Start
    private var latestDeliveredStartId: Int = 0
    private var activeSessionStartId: Int = 0
    @Volatile private var isStartPendingOrActiveOnMain: Boolean = false
    private var pendingStopRunnable: Runnable? = null
    private val stopRequestedUpToStartId = AtomicInteger(0)

    // Magic Capsule notification state & zombie-notification guard
    private val sessionGeneration = AtomicLong(0L)
    @Volatile private var sessionStartTimeMs: Long = 0L
    @Volatile private var activeLiveCapsuleEnabled: Boolean = true
    @Volatile private var isScreenOff: Boolean = false
    @Volatile private var lastPostedChannelId: String? = null
    @Volatile private var isLockReceiverRegistered: Boolean = false

    private val lockStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenOff = true
                    if (isStartPendingOrActiveOnMain || DubbingSessionRepository.isDubbingRunning.value) {
                        scheduleCapsuleUpdate(DubbingSessionRepository.connectionState.value, immediate = true)
                    }
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    isScreenOff = false
                    if (isStartPendingOrActiveOnMain || DubbingSessionRepository.isDubbingRunning.value) {
                        scheduleCapsuleUpdate(DubbingSessionRepository.connectionState.value, immediate = true)
                    }
                }
            }
        }
    }

    @Volatile private var activeDubbingMode: String = UserPreferencesRepository.MODE_HYBRID
    @Volatile private var activeAppLocale: String = AppConstants.LOCALE_SYSTEM
    @Volatile private var currentSessionIdForCapture: Long = 0L

    override fun onCreate() {
        super.onCreate()
        preferencesRepository = UserPreferencesRepository(applicationContext)
        DailyStatsRepository.init(applicationContext)
        ensureNotificationChannels(this)

        capsuleCoalescer = LiveCapsuleCoalescer(
            scope = serviceScope,
            minGapMs = AppConstants.LIVE_CAPSULE_MIN_GAP_MS,
            nowMs = { SystemClock.elapsedRealtime() },
            isGenerationValid = { gen ->
                gen == sessionGeneration.get() &&
                    (isStartPendingOrActiveOnMain || DubbingSessionRepository.isDubbingRunning.value)
            },
            onDispatch = { state -> postCapsuleNotification(state) }
        )

        val lockFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(this, lockStateReceiver, lockFilter, ContextCompat.RECEIVER_EXPORTED)
            isLockReceiverRegistered = true
        }

        val client = OkHttpClient.Builder()
            .pingInterval(15, TimeUnit.SECONDS)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
        okHttpClient = client

        webSocketManager = ALADWebSocketManager(client).apply {
            onEvent = { event ->
                sessionActor.send(SessionCommand.WsEvent(event))
            }
            onUsageMetadataReceived = { promptDelta, responseDelta ->
                DailyStatsRepository.onUsageMetadata(promptDelta, responseDelta)
            }
            onTextMessageReceived = { textDelta ->
                if (activeDubbingMode != UserPreferencesRepository.MODE_AUDIO_ONLY) {
                    DubbingSessionRepository.appendSubtitleText(textDelta)
                }
            }
            onSourceTextReceived = { sourceChunk ->
                if (activeDubbingMode != UserPreferencesRepository.MODE_AUDIO_ONLY) {
                    DubbingSessionRepository.appendSourceSubtitleText(sourceChunk)
                }
            }
            onBinaryMessageReceived = { audioChunk ->
                if (activeDubbingMode != UserPreferencesRepository.MODE_SUBTITLE_ONLY) {
                    audioPlayerRef.get()?.playAudioData(audioChunk)
                }
            }
        }

        sessionActor = SessionCommandActor(
            parentScope = serviceScope,
            runtime = createSessionRuntime()
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestDeliveredStartId = maxOf(latestDeliveredStartId, startId)
        if (intent == null) {
            if (!isStartPendingOrActiveOnMain && !DubbingSessionRepository.isDubbingRunning.value) {
                stopSelfResult(latestDeliveredStartId)
            }
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_START -> {
                cancelPendingStopRunnable()

                val startedReceiver = IntentCompat.getParcelableExtra(
                    intent,
                    EXTRA_STARTED_RECEIVER,
                    ResultReceiver::class.java
                )

                val serviceType = foregroundServiceType()
                if (isStartPendingOrActiveOnMain) {
                    val currentState = buildImmediateCapsuleState(
                        connectionState = DubbingSessionRepository.connectionState.value
                            .takeIf { it.isRunning } ?: ConnectionState.CONNECTING
                    )
                    val (channelId, notification) = buildCapsuleNotification(resolveLocalizedContext(), currentState)
                    runCatching {
                        startForeground(NOTIFICATION_ID, notification, serviceType)
                        lastPostedChannelId = channelId
                    }
                    startedReceiver?.send(Activity.RESULT_OK, null)
                    return START_NOT_STICKY
                }

                // Fresh session: set chronometer base once and advance generation to drop any stale updates
                sessionStartTimeMs = System.currentTimeMillis()
                sessionGeneration.incrementAndGet()
                lastPostedChannelId = null
                serviceScope.launch { capsuleCoalescer.cancelPending() }

                val initialState = buildImmediateCapsuleState(ConnectionState.CONNECTING)
                val (initialChannelId, notification) = buildCapsuleNotification(resolveLocalizedContext(), initialState)

                try {
                    // 1. startForeground() synchronously on Main (Android 14 FGS contract)
                    startForeground(NOTIFICATION_ID, notification, serviceType)
                    lastPostedChannelId = initialChannelId
                } catch (e: Exception) {
                    Log.e(TAG, "startForeground failed", e)
                    GlobalDiagnosticBuffer.append("E", ErrorCategory.AUDIO.wireName, "startForeground failed: ${e.message}")
                    DubbingSessionRepository.updateSessionState(
                        state = ConnectionState.ERROR,
                        errorCategory = ErrorCategory.AUDIO,
                        activeModel = null
                    )
                    startedReceiver?.send(Activity.RESULT_CANCELED, null)
                    if (activeSessionStartId == 0) {
                        stopSelfResult(latestDeliveredStartId)
                    }
                    return START_NOT_STICKY
                }

                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
                if (resultCode != Activity.RESULT_OK || data == null) {
                    GlobalDiagnosticBuffer.append("W", ErrorCategory.AUDIO.wireName, "Missing MediaProjection intent data")
                    startedReceiver?.send(Activity.RESULT_CANCELED, null)
                    if (activeSessionStartId == 0) {
                        sessionGeneration.incrementAndGet()
                        lastPostedChannelId = null
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelfResult(latestDeliveredStartId)
                    }
                    return START_NOT_STICKY
                }

                // 2. getMediaProjection() synchronously after startForeground
                val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                val projection = try {
                    projectionManager.getMediaProjection(resultCode, data)
                } catch (e: Exception) {
                    Log.e(TAG, "getMediaProjection failed", e)
                    GlobalDiagnosticBuffer.append("E", ErrorCategory.AUDIO.wireName, "getMediaProjection threw: ${e.message}")
                    null
                }

                if (projection == null) {
                    GlobalDiagnosticBuffer.append("E", ErrorCategory.AUDIO.wireName, "getMediaProjection unavailable")
                    DubbingSessionRepository.updateSessionState(
                        state = ConnectionState.ERROR,
                        errorCategory = ErrorCategory.AUDIO,
                        activeModel = null
                    )
                    startedReceiver?.send(Activity.RESULT_CANCELED, null)
                    if (activeSessionStartId == 0) {
                        sessionGeneration.incrementAndGet()
                        lastPostedChannelId = null
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelfResult(latestDeliveredStartId)
                    }
                    return START_NOT_STICKY
                }

                // 3. registerCallback() synchronously before capture
                val boundStartId = startId
                val cb = object : MediaProjection.Callback() {
                    override fun onStop() {
                        if (activeSessionStartId != boundStartId) return
                        GlobalDiagnosticBuffer.append("I", "SYSTEM", "MediaProjection stopped by OS")
                        markStopRequestedOnMain()
                        sessionActor.send(SessionCommand.StopSession(StopReason.MEDIA_PROJECTION_STOP))
                    }
                }
                try {
                    projection.registerCallback(cb, mainHandler)
                } catch (e: Exception) {
                    Log.e(TAG, "registerCallback failed", e)
                    runCatching { projection.stop() }
                    GlobalDiagnosticBuffer.append("E", ErrorCategory.AUDIO.wireName, "registerCallback failed: ${e.message}")
                    DubbingSessionRepository.updateSessionState(
                        state = ConnectionState.ERROR,
                        errorCategory = ErrorCategory.AUDIO,
                        activeModel = null
                    )
                    startedReceiver?.send(Activity.RESULT_CANCELED, null)
                    if (activeSessionStartId == 0) {
                        sessionGeneration.incrementAndGet()
                        lastPostedChannelId = null
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelfResult(latestDeliveredStartId)
                    }
                    return START_NOT_STICKY
                }

                val oldProj: MediaProjection?
                val oldCb: MediaProjection.Callback?
                synchronized(projectionLock) {
                    oldProj = mediaProjection
                    oldCb = projectionCallback
                    projectionCallback = cb
                    mediaProjection = projection
                    mediaProjectionStartId = boundStartId
                }
                if (oldProj != null) {
                    if (oldCb != null) runCatching { oldProj.unregisterCallback(oldCb) }
                    runCatching { oldProj.stop() }
                }

                activeSessionStartId = startId
                isStartPendingOrActiveOnMain = true
                startedReceiver?.send(Activity.RESULT_OK, null)

                sessionActor.send(SessionCommand.BootstrapAndStart(startId))
            }

            ACTION_TOGGLE_MUTE -> {
                if (!isStartPendingOrActiveOnMain && !DubbingSessionRepository.isDubbingRunning.value) {
                    stopSelfResult(latestDeliveredStartId)
                    return START_NOT_STICKY
                }
                DubbingSessionRepository.toggleDubbingMute()
                scheduleCapsuleUpdate(DubbingSessionRepository.connectionState.value, immediate = true)
            }

            ACTION_STOP -> {
                sessionGeneration.incrementAndGet()
                serviceScope.launch { capsuleCoalescer.cancelPending() }
                markStopRequestedOnMain()
                sessionActor.send(SessionCommand.StopSession(StopReason.USER_STOP))
            }

            else -> {
                if (!isStartPendingOrActiveOnMain && !DubbingSessionRepository.isDubbingRunning.value) {
                    stopSelfResult(latestDeliveredStartId)
                }
            }
        }

        return START_NOT_STICKY
    }

    private fun markStopRequestedOnMain() {
        stopRequestedUpToStartId.set(activeSessionStartId)
        isStartPendingOrActiveOnMain = false
    }

    private fun cancelPendingStopRunnable() {
        pendingStopRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingStopRunnable = null
    }

    private fun startSettingsObservers(
        initialLang: String,
        initialDialect: String,
        initialMode: String,
        initialBgDuck: String,
        initialEq: Boolean,
        initialGtcrn: Boolean
    ) {
        val job = serviceScope.launch {
            launch {
                combine(
                    DubbingSessionRepository.dubbingVolume,
                    DubbingSessionRepository.isDubbingMuted
                ) { vol, muted -> vol to muted }.collect { (vol, muted) ->
                    audioPlayerRef.get()?.setDubbingAudio(vol, muted)
                }
            }

            launch {
                combine(
                    DubbingSessionRepository.originalVolumeRatio,
                    DubbingSessionRepository.isOriginalMuted
                ) { ratio, muted -> ratio to muted }.collect { (ratio, muted) ->
                    audioPlayerRef.get()?.setOriginalMediaAudio(ratio, muted)
                }
            }

            launch {
                preferencesRepository.voicePersonaFlow.collect { newVoice ->
                    audioPlayerRef.get()?.setVoicePersona(newVoice)
                }
            }

            launch {
                var lastMode = initialMode
                preferencesRepository.dubbingModeFlow.collect { newMode ->
                    activeDubbingMode = newMode
                    if (newMode != lastMode) {
                        lastMode = newMode
                        val voice = preferencesRepository.voicePersonaFlow.first()
                        sessionActor.send(SessionCommand.UpdateDubbingMode(newMode, voice))
                    }
                }
            }

            launch {
                var lastBgDuck = initialBgDuck
                preferencesRepository.bgDuckingModeFlow.collect { mode ->
                    if (mode != lastBgDuck) {
                        lastBgDuck = mode
                        sessionActor.send(SessionCommand.HotUpdateAudioConfig(bgDuckingMode = mode))
                    }
                }
            }

            launch {
                var lastEq = initialEq
                preferencesRepository.voiceClarityEqEnabledFlow.collect { enabled ->
                    if (enabled != lastEq) {
                        lastEq = enabled
                        sessionActor.send(SessionCommand.HotUpdateAudioConfig(voiceClarityEqEnabled = enabled))
                    }
                }
            }

            launch {
                var lastGtcrn = initialGtcrn
                preferencesRepository.inputBgmFilterEnabledFlow.collect { enabled ->
                    if (enabled != lastGtcrn) {
                        lastGtcrn = enabled
                        sessionActor.send(SessionCommand.HotUpdateAudioConfig(inputBgmFilterEnabled = enabled))
                    }
                }
            }

            launch {
                preferencesRepository.showDualSubtitlesFlow.collect { show ->
                    DubbingSessionRepository.setShowDualSubtitles(show)
                }
            }

            // Single atomic (targetLang, targetDialect) DataStore flow eliminates torn double-reconnects
            launch {
                var lastLang = initialLang
                var lastDialect = initialDialect
                preferencesRepository.targetLangAndDialectFlow.collect { (newLang, newDialect) ->
                    if (newLang != lastLang || newDialect != lastDialect) {
                        lastLang = newLang
                        lastDialect = newDialect
                        val key = preferencesRepository.apiKeyFlow.first()
                        val voice = preferencesRepository.voicePersonaFlow.first()
                        sessionActor.send(
                            SessionCommand.SwitchTarget(
                                targetLang = newLang,
                                targetDialect = newDialect,
                                voicePersona = voice,
                                apiKey = key
                            )
                        )
                    }
                }
            }

            // Refresh notification strings in place when app_locale changes (no WS disconnect)
            launch {
                preferencesRepository.appLocaleFlow.collect { newLocale ->
                    activeAppLocale = newLocale
                    if (isStartPendingOrActiveOnMain || DubbingSessionRepository.isDubbingRunning.value) {
                        scheduleCapsuleUpdate(DubbingSessionRepository.connectionState.value, immediate = true)
                    }
                }
            }

            // Refresh Magic Capsule immediately when dubbing mute toggles (no WS disconnect)
            launch {
                var firstEmission = true
                DubbingSessionRepository.isDubbingMuted.collect {
                    if (firstEmission) {
                        firstEmission = false
                        return@collect
                    }
                    if (isStartPendingOrActiveOnMain || DubbingSessionRepository.isDubbingRunning.value) {
                        scheduleCapsuleUpdate(DubbingSessionRepository.connectionState.value, immediate = true)
                    }
                }
            }

            // Hot-toggle Magic Capsule channel/promotion without restarting FGS or WS
            launch {
                var firstEmission = true
                preferencesRepository.liveCapsuleEnabledFlow.collect { enabled ->
                    activeLiveCapsuleEnabled = enabled
                    if (firstEmission) {
                        firstEmission = false
                        return@collect
                    }
                    if (isStartPendingOrActiveOnMain || DubbingSessionRepository.isDubbingRunning.value) {
                        scheduleCapsuleUpdate(DubbingSessionRepository.connectionState.value, immediate = true)
                    }
                }
            }
        }
        settingsObservationRef.getAndSet(job)?.cancel()
    }

    private fun createSessionRuntime(): SessionRuntime = object : SessionRuntime {
        override suspend fun loadStartConfig(): SessionStartConfig {
            val snap = preferencesRepository.readSnapshot()
            activeDubbingMode = snap.dubbingMode
            activeAppLocale = snap.appLocale
            activeLiveCapsuleEnabled = snap.liveCapsuleEnabled
            updateNotification(ConnectionState.CONNECTING)

            DubbingSessionRepository.setDubbingVolume(snap.volumeRatio)
            DubbingSessionRepository.setDubbingMuted(snap.isDubbingMuted)
            DubbingSessionRepository.setOriginalVolumeRatio(snap.originalVolume)
            DubbingSessionRepository.setOriginalMuted(snap.isOriginalMuted)
            DubbingSessionRepository.setShowDualSubtitles(snap.showDualSubtitles)

            startSettingsObservers(
                initialLang = snap.targetLang,
                initialDialect = snap.targetDialect,
                initialMode = snap.dubbingMode,
                initialBgDuck = snap.bgDuckingMode,
                initialEq = snap.voiceClarityEqEnabled,
                initialGtcrn = snap.inputBgmFilterEnabled
            )

            return SessionStartConfig(
                apiKey = snap.apiKey,
                selectedModel = snap.selectedModel,
                targetLang = snap.targetLang,
                targetDialect = snap.targetDialect,
                voicePersona = snap.voicePersona,
                dubbingMode = snap.dubbingMode,
                bgDuckingMode = snap.bgDuckingMode,
                voiceClarityEqEnabled = snap.voiceClarityEqEnabled,
                inputBgmFilterEnabled = snap.inputBgmFilterEnabled
            )
        }

        override fun isStopPendingForStart(startId: Int): Boolean {
            return startId > 0 && stopRequestedUpToStartId.get() >= startId
        }

        override fun stopSettingsObservers() {
            settingsObservationRef.getAndSet(null)?.cancel()
        }

        override fun onSessionStateChanged(
            state: ConnectionState,
            errorCategory: ErrorCategory,
            activeSessionModel: String?
        ) {
            DubbingSessionRepository.updateSessionState(
                state = state,
                errorCategory = errorCategory,
                activeModel = activeSessionModel
            )
            if (state.isRunning) {
                updateNotification(state)
            }
        }

        override fun clearSubtitles() {
            DubbingSessionRepository.clearSubtitle()
        }

        override suspend fun ensureCurrentDay() {
            DailyStatsRepository.ensureCurrentDay()
        }

        override suspend fun recordFirstReady() {
            DailyStatsRepository.recordFirstReady()
        }

        override suspend fun recordQuota429(nowEpochMs: Long) {
            DailyStatsRepository.recordQuota429(nowEpochMs)
        }

        override fun onReadyClockStarted() {
            DailyStatsRepository.onReadyStarted()
        }

        override suspend fun checkpointStats(pauseClock: Boolean) {
            DailyStatsRepository.checkpoint(pauseClock = pauseClock)
        }

        override suspend fun flushStatsOnStop() {
            DailyStatsRepository.checkpoint(pauseClock = true)
        }

        override fun startPlayerIfNeeded(dubbingMode: String, voicePersona: String) {
            if (dubbingMode == UserPreferencesRepository.MODE_SUBTITLE_ONLY) return
            ensurePlayerInternal(
                voicePersona = voicePersona,
                bgDuckingMode = AppConstants.DEFAULT_BG_DUCKING_MODE,
                eqEnabled = true
            )
        }

        override fun ensurePlayerStarted(
            dubbingMode: String,
            voicePersona: String,
            config: SessionStartConfig
        ) {
            if (dubbingMode == UserPreferencesRepository.MODE_SUBTITLE_ONLY) return
            ensurePlayerInternal(
                voicePersona = voicePersona,
                bgDuckingMode = config.bgDuckingMode,
                eqEnabled = config.voiceClarityEqEnabled
            )
        }

        override fun setPlayerSubtitleOnly(subtitleOnly: Boolean) {
            audioPlayerRef.get()?.setSubtitleOnlyMode(subtitleOnly)
        }

        override fun applyHotAudioConfig(
            bgDuckingMode: String?,
            voiceClarityEqEnabled: Boolean?,
            inputBgmFilterEnabled: Boolean?
        ) {
            val player = audioPlayerRef.get()
            if (bgDuckingMode != null) {
                player?.setBgDuckingMode(bgDuckingMode)
            }
            if (voiceClarityEqEnabled != null) {
                player?.setVoiceClarityEqEnabled(voiceClarityEqEnabled)
            }
            if (inputBgmFilterEnabled != null) {
                applyGtcrnEnabledOnDomain3(inputBgmFilterEnabled)
            }
        }

        override suspend fun stopPlayer() {
            audioPlayerRef.getAndSet(null)?.stopAndJoin()
        }

        override fun startCapture() {
            val projection = synchronized(projectionLock) { mediaProjection }
                ?: throw IllegalStateException("MediaProjection unavailable")
            val activeManager = getOrCreateCaptureManager()
            val sessionTag = currentSessionIdForCapture
            val sink = S2sWebSocketSink { pcmData ->
                webSocketManager?.sendAudioData(pcmData)
            }
            audioPlayerRef.get()?.setCapturingMode(true)
            activeManager.startCapture(
                mediaProjection = projection,
                appUid = applicationInfo.uid,
                sink = sink,
                noiseSuppressor = gtcrnSuppressorRef.get(),
                onAmplitudeSample = { pcmData ->
                    val currentAmp = DubbingSessionRepository.audioAmplitude.value
                    val newAmp = AudioUtils.processPcmAmplitude(pcmData, currentAmp)
                    DubbingSessionRepository.setAudioAmplitude(newAmp)
                },
                onSilenceWarningChanged = { warn ->
                    DubbingSessionRepository.setCaptureSilenceWarning(warn)
                },
                onError = { errMsg ->
                    sessionActor.send(SessionCommand.CaptureError(sessionTag, errMsg))
                }
            )
        }

        override fun stopCapture() {
            audioCaptureRef.getAndSet(null)?.stopCapture()
            DubbingSessionRepository.setCaptureSilenceWarning(false)
        }

        override fun releaseGtcrn() {
            gtcrnSuppressorRef.getAndSet(null)?.markClosingAndReleaseIfIdle()
        }

        override fun openWebSocket(
            sessionId: Long,
            attempt: Int,
            apiKey: String,
            activeSessionModel: String,
            targetLang: String,
            targetDialect: String,
            voicePersona: String
        ) {
            currentSessionIdForCapture = sessionId
            webSocketManager?.connect(
                sessionId = sessionId,
                attempt = attempt,
                apiKey = apiKey,
                activeSessionModel = activeSessionModel,
                targetLang = targetLang,
                targetDialect = targetDialect,
                voicePersona = voicePersona
            )
        }

        override fun closeWebSocket(code: Int, reason: String) {
            webSocketManager?.disconnect(code, reason)
        }

        override fun stopMediaProjection() {
            stopProjectionSafely(forStartId = 0)
        }

        override fun stopMediaProjectionForStart(startId: Int) {
            stopProjectionSafely(forStartId = startId)
        }

        override fun requestServiceStop(startId: Int) {
            val runnable = Runnable {
                pendingStopRunnable = null
                val stopIdToUse = resolveStopStartIdToUse(
                    requestStartId = startId,
                    activeSessionStartId = activeSessionStartId,
                    isStartPendingOrActiveOnMain = isStartPendingOrActiveOnMain,
                    latestDeliveredStartId = latestDeliveredStartId
                ) ?: return@Runnable
                sessionGeneration.incrementAndGet()
                lastPostedChannelId = null
                serviceScope.launch { capsuleCoalescer.cancelPending() }
                activeSessionStartId = 0
                isStartPendingOrActiveOnMain = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                if (stopIdToUse > 0) {
                    stopSelfResult(stopIdToUse)
                } else {
                    stopSelf()
                }
            }
            mainHandler.post {
                cancelPendingStopRunnable()
                pendingStopRunnable = runnable
                runnable.run()
            }
        }

        override fun logDiagnostic(level: String, category: String, message: String, activeApiKey: String) {
            GlobalDiagnosticBuffer.append(level, category, message, activeApiKey)
        }
    }

    private fun ensurePlayerInternal(
        voicePersona: String,
        bgDuckingMode: String,
        eqEnabled: Boolean
    ) {
        val existing = audioPlayerRef.get()
        if (existing != null) {
            existing.setVoicePersona(voicePersona)
            existing.setBgDuckingMode(bgDuckingMode)
            existing.setVoiceClarityEqEnabled(eqEnabled)
            return
        }
        val player = AudioPlayerManager(
            context = applicationContext,
            onDuckingStateChanged = { ducking ->
                DubbingSessionRepository.setAiSpeakingDucking(ducking)
            }
        )
        player.setVoicePersona(voicePersona)
        player.setBgDuckingMode(bgDuckingMode)
        player.setVoiceClarityEqEnabled(eqEnabled)
        player.setCapturingMode(true)
        player.start()
        player.setDubbingAudio(
            DubbingSessionRepository.dubbingVolume.value,
            DubbingSessionRepository.isDubbingMuted.value
        )
        player.setOriginalMediaAudio(
            DubbingSessionRepository.originalVolumeRatio.value,
            DubbingSessionRepository.isOriginalMuted.value
        )
        val previous = audioPlayerRef.getAndSet(player)
        previous?.stop()
    }

    private fun applyGtcrnEnabledOnDomain3(enable: Boolean) {
        if (!enable) {
            gtcrnSuppressorRef.get()?.setEnabled(false)
            return
        }
        val suppressor = gtcrnSuppressorRef.get() ?: GtcrnNoiseSuppressor.createForAndroid(applicationContext).also {
            if (!gtcrnSuppressorRef.compareAndSet(null, it)) {
                it.markClosingAndReleaseIfIdle()
            }
        }
        val active = gtcrnSuppressorRef.get() ?: suppressor
        val loaded = active.setEnabled(true)
        audioCaptureRef.get()?.setNoiseSuppressor(active)
        if (!loaded) {
            GlobalDiagnosticBuffer.append("W", ErrorCategory.AUDIO.wireName, "GTCRN unavailable; using raw capture bypass")
        }
    }

    private fun getOrCreateCaptureManager(): AudioCaptureManager {
        val existing = audioCaptureRef.get()
        if (existing != null) return existing
        val created = AudioCaptureManager()
        return if (audioCaptureRef.compareAndSet(null, created)) {
            created
        } else {
            audioCaptureRef.get() ?: created
        }
    }

    private fun stopProjectionSafely(forStartId: Int = 0) {
        val proj: MediaProjection?
        val cb: MediaProjection.Callback?
        synchronized(projectionLock) {
            if (forStartId > 0 && mediaProjectionStartId != forStartId) {
                return
            }
            proj = mediaProjection
            cb = projectionCallback
            mediaProjection = null
            projectionCallback = null
            mediaProjectionStartId = 0
        }
        if (proj != null) {
            if (cb != null) {
                runCatching { proj.unregisterCallback(cb) }
            }
            runCatching { proj.stop() }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        sessionGeneration.incrementAndGet()
        lastPostedChannelId = null
        cancelPendingStopRunnable()
        isStartPendingOrActiveOnMain = false
        settingsObservationRef.getAndSet(null)?.cancel()

        if (isLockReceiverRegistered) {
            runCatching { unregisterReceiver(lockStateReceiver) }
            isLockReceiverRegistered = false
        }
        HyperOsFocusAdapter.invalidateFocusCache()

        stopProjectionSafely()
        webSocketManager?.disconnect(1000, "Service destroyed")

        val wasRunning = DubbingSessionRepository.isDubbingRunning.value
        if (wasRunning) {
            // Non-blocking flush on Main
            DailyStatsRepository.flushOnStopAsync()
            DubbingSessionRepository.resetSession()
        }

        val captureToStop = audioCaptureRef.getAndSet(null)
        val gtcrnToClose = gtcrnSuppressorRef.getAndSet(null)
        val playerToStop = audioPlayerRef.getAndSet(null)
        if (captureToStop != null || gtcrnToClose != null || playerToStop != null) {
            Thread({
                captureToStop?.stopCapture()
                gtcrnToClose?.markClosingAndReleaseIfIdle()
                playerToStop?.stop()
            }, "AladDestroyTeardown").start()
        }

        if (::sessionActor.isInitialized) {
            sessionActor.close()
        }
        serviceScope.cancel()
        runCatching { okHttpClient?.connectionPool?.evictAll() }
        okHttpClient = null
        super.onDestroy()
    }

    private fun resolveLocalizedContext(): Context {
        return LocaleHelper.localizedContext(this, activeAppLocale)
    }

    private fun foregroundServiceType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        }
    }

    private fun computeIsLocked(): Boolean {
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return isScreenOff || (keyguardManager?.isKeyguardLocked == true)
    }

    private fun buildImmediateCapsuleState(connectionState: ConnectionState): CapsuleState {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val canPromote = LiveCapsuleManager.canPostPromotedNotifications(notificationManager)
        val startMs = sessionStartTimeMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        return CapsuleState(
            connectionState = connectionState,
            isMuted = DubbingSessionRepository.isDubbingMuted.value,
            liveCapsuleEnabled = activeLiveCapsuleEnabled,
            isLocked = computeIsLocked(),
            appLocale = activeAppLocale,
            sessionStartTimeMs = startMs,
            sessionGeneration = sessionGeneration.get(),
            canPromoteAndroid16 = canPromote,
            canShowHyperOsFocus = false
        )
    }

    private fun updateNotification(state: ConnectionState) {
        scheduleCapsuleUpdate(state, immediate = false)
    }

    private fun scheduleCapsuleUpdate(state: ConnectionState, immediate: Boolean) {
        if (!state.isRunning || (!isStartPendingOrActiveOnMain && !DubbingSessionRepository.isDubbingRunning.value)) {
            return
        }
        val gen = sessionGeneration.get()
        serviceScope.launch {
            if (gen != sessionGeneration.get()) return@launch
            if (!isStartPendingOrActiveOnMain && !DubbingSessionRepository.isDubbingRunning.value) return@launch
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val canPromote = LiveCapsuleManager.canPostPromotedNotifications(notificationManager)
            val canHyperOs = if (activeLiveCapsuleEnabled) {
                HyperOsFocusAdapter.canShowFocus(applicationContext)
            } else {
                false
            }
            val startMs = sessionStartTimeMs.takeIf { it > 0L } ?: System.currentTimeMillis()
            val capsuleState = CapsuleState(
                connectionState = state,
                isMuted = DubbingSessionRepository.isDubbingMuted.value,
                liveCapsuleEnabled = activeLiveCapsuleEnabled,
                isLocked = computeIsLocked(),
                appLocale = activeAppLocale,
                sessionStartTimeMs = startMs,
                sessionGeneration = gen,
                canPromoteAndroid16 = canPromote,
                canShowHyperOsFocus = canHyperOs
            )
            capsuleCoalescer.update(capsuleState, immediate = immediate)
        }
    }

    private fun postCapsuleNotification(state: CapsuleState) {
        if (state.sessionGeneration != sessionGeneration.get()) return
        if (!isStartPendingOrActiveOnMain && !DubbingSessionRepository.isDubbingRunning.value) return
        runCatching {
            val localizedCtx = resolveLocalizedContext()
            ensureNotificationChannels(localizedCtx)
            val (channelId, notification) = buildCapsuleNotification(localizedCtx, state)
            if (state.sessionGeneration != sessionGeneration.get()) return
            if (channelId != lastPostedChannelId) {
                mainHandler.post {
                    if (state.sessionGeneration != sessionGeneration.get()) return@post
                    if (!isStartPendingOrActiveOnMain && !DubbingSessionRepository.isDubbingRunning.value) return@post
                    runCatching {
                        startForeground(NOTIFICATION_ID, notification, foregroundServiceType())
                        lastPostedChannelId = channelId
                    }
                }
            } else {
                val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                notificationManager.notify(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun ensureNotificationChannels(ctx: Context) {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        LiveCapsuleManager.ensureNotificationChannels(ctx, notificationManager)
    }

    private fun buildCapsuleNotification(ctx: Context, state: CapsuleState): Pair<String, Notification> {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            LiveCapsuleManager.REQUEST_CODE_CONTENT,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val toggleMuteIntent = Intent(this, AudioDubbingForegroundService::class.java).apply {
            action = ACTION_TOGGLE_MUTE
        }
        val toggleMutePendingIntent = PendingIntent.getService(
            this,
            LiveCapsuleManager.REQUEST_CODE_TOGGLE_MUTE,
            toggleMuteIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopPendingIntent = PendingIntent.getService(
            this,
            LiveCapsuleManager.REQUEST_CODE_STOP,
            StartCoordinator.buildStopServiceIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return LiveCapsuleManager.buildNotification(
            ctx = ctx,
            state = state,
            contentIntent = contentPendingIntent,
            toggleMuteIntent = toggleMutePendingIntent,
            stopIntent = stopPendingIntent
        )
    }
}

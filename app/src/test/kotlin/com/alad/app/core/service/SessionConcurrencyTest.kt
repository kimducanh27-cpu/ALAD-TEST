package com.alad.app.core.service

import android.Manifest
import com.alad.app.core.config.AppConstants
import com.alad.app.core.model.ConnectionState
import com.alad.app.core.model.ErrorCategory
import com.alad.app.core.model.WebSocketEvent
import com.alad.app.data.repository.DailyStatsManager
import com.alad.app.data.repository.DubbingSessionRepository
import com.alad.app.data.repository.InMemoryDailyStatsStore
import com.alad.app.data.repository.UserPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class SessionConcurrencyTest {

    private data class WsOpenCall(
        val sessionId: Long,
        val attempt: Int,
        val model: String,
        val targetLang: String,
        val targetDialect: String
    )

    private class FakeSessionRuntime(
        private val dailyStats: DailyStatsManager? = null
    ) : SessionRuntime {
        val stateHistory = mutableListOf<Pair<ConnectionState, ErrorCategory>>()
        val openedSockets = mutableListOf<WsOpenCall>()
        val diagnostics = mutableListOf<Triple<String, String, String>>()
        val teardownOrder = mutableListOf<String>()

        var currentState: ConnectionState = ConnectionState.IDLE
        var currentError: ErrorCategory = ErrorCategory.NONE
        var currentActiveModel: String? = null

        var clearSubtitlesCount = 0
        var firstReadyCount = 0
        var quota429Timestamps = mutableListOf<Long>()
        var readyClockStartedCount = 0
        var checkpointCount = 0
        var pauseCheckpointCount = 0
        var flushOnStopCount = 0
        var playerStartCount = 0
        var playerStopCount = 0
        var playerSubtitleOnlyStates = mutableListOf<Boolean>()
        var hotAudioConfigCount = 0
        var captureStartCount = 0
        var captureStopCount = 0
        var wsCloseCount = 0
        var projectionStopCount = 0
        var serviceStopCount = 0
        var lastServiceStopStartId = -1
        var gtcrnReleaseCount = 0

        var bootstrapConfig: SessionStartConfig? = null
        var stopPendingUpToStartId: Int = 0
        var captureStartException: Throwable? = null
        var startPlayerException: Throwable? = null

        override suspend fun loadStartConfig(): SessionStartConfig? = bootstrapConfig

        override fun isStopPendingForStart(startId: Int): Boolean {
            return startId > 0 && stopPendingUpToStartId >= startId
        }

        override fun stopSettingsObservers() {
            teardownOrder.add("stopSettingsObservers")
        }

        override fun onSessionStateChanged(
            state: ConnectionState,
            errorCategory: ErrorCategory,
            activeSessionModel: String?
        ) {
            currentState = state
            currentError = errorCategory
            currentActiveModel = activeSessionModel
            stateHistory.add(state to errorCategory)
            DubbingSessionRepository.updateSessionState(
                state = state,
                errorCategory = errorCategory,
                activeModel = activeSessionModel
            )
        }

        override fun clearSubtitles() {
            clearSubtitlesCount++
            DubbingSessionRepository.clearSubtitle()
        }

        override suspend fun ensureCurrentDay() {
            dailyStats?.ensureCurrentDay()
        }

        override suspend fun recordFirstReady() {
            firstReadyCount++
            dailyStats?.recordFirstReady()
        }

        override suspend fun recordQuota429(nowEpochMs: Long) {
            quota429Timestamps.add(nowEpochMs)
            dailyStats?.recordQuota429(nowEpochMs)
        }

        override fun onReadyClockStarted() {
            readyClockStartedCount++
            dailyStats?.onReadyStarted()
        }

        override suspend fun checkpointStats(pauseClock: Boolean) {
            checkpointCount++
            if (pauseClock) pauseCheckpointCount++
            dailyStats?.checkpoint(pauseClock = pauseClock)
        }

        override suspend fun flushStatsOnStop() {
            teardownOrder.add("flushStatsOnStop")
            flushOnStopCount++
            dailyStats?.checkpoint(pauseClock = true)
        }

        override fun startPlayerIfNeeded(dubbingMode: String, voicePersona: String) {
            startPlayerException?.let { throw it }
            playerStartCount++
        }

        override fun setPlayerSubtitleOnly(subtitleOnly: Boolean) {
            playerSubtitleOnlyStates.add(subtitleOnly)
        }

        override fun applyHotAudioConfig(
            bgDuckingMode: String?,
            voiceClarityEqEnabled: Boolean?,
            inputBgmFilterEnabled: Boolean?
        ) {
            hotAudioConfigCount++
        }

        override suspend fun stopPlayer() {
            teardownOrder.add("stopPlayer")
            playerStopCount++
        }

        override fun startCapture() {
            captureStartException?.let { throw it }
            captureStartCount++
        }

        override fun stopCapture() {
            teardownOrder.add("stopCapture")
            captureStopCount++
        }

        override fun releaseGtcrn() {
            teardownOrder.add("releaseGtcrn")
            gtcrnReleaseCount++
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
            openedSockets.add(WsOpenCall(sessionId, attempt, activeSessionModel, targetLang, targetDialect))
        }

        override fun closeWebSocket(code: Int, reason: String) {
            teardownOrder.add("closeWebSocket")
            wsCloseCount++
        }

        override fun stopMediaProjection() {
            teardownOrder.add("stopMediaProjection")
            projectionStopCount++
        }

        override fun requestServiceStop(startId: Int) {
            serviceStopCount++
            lastServiceStopStartId = startId
        }

        override fun logDiagnostic(level: String, category: String, message: String, activeApiKey: String) {
            diagnostics.add(Triple(level, category, message))
        }
    }

    private val defaultStartConfig = SessionStartConfig(
        apiKey = "AQ.ValidKey123",
        selectedModel = AppConstants.MODEL_GEMINI_4_LIVE_TRANSLATE,
        targetLang = "vi",
        targetDialect = "",
        voicePersona = "Puck",
        dubbingMode = UserPreferencesRepository.MODE_HYBRID
    )

    @Before
    fun resetRepo() {
        DubbingSessionRepository.resetSession()
    }

    @Test
    fun startThenEarlyStopDuringBootstrapAndConnectingNeverOpensLeakedSession() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeSessionRuntime().apply {
            bootstrapConfig = defaultStartConfig
            stopPendingUpToStartId = 1
        }
        val actor = SessionCommandActor(backgroundScope, runtime, actorDispatcher = dispatcher)

        // Case 1: Stop arrives while BootstrapAndStart(1) is queued -> zero WS opened, clean IDLE
        actor.send(SessionCommand.BootstrapAndStart(startId = 1))
        actor.send(SessionCommand.StopSession(StopReason.USER_STOP))
        runCurrent()
        assertEquals(ConnectionState.IDLE, runtime.currentState)
        assertEquals(ErrorCategory.NONE, runtime.currentError)
        assertEquals(0, runtime.openedSockets.size)
        assertEquals(1, runtime.lastServiceStopStartId)

        // Case 2: Start(2) connects -> early Stop before SetupComplete -> late SetupComplete ignored
        runtime.stopPendingUpToStartId = 0
        actor.send(SessionCommand.StartSession(defaultStartConfig, startId = 2))
        runCurrent()
        assertEquals(ConnectionState.CONNECTING, runtime.currentState)
        assertEquals(0, runtime.captureStartCount)
        assertEquals(1, runtime.openedSockets.size)

        // Duplicate StartSession while already CONNECTING must be idempotently ignored
        actor.send(SessionCommand.StartSession(defaultStartConfig, startId = 3))
        runCurrent()
        assertEquals(1, runtime.openedSockets.size)

        actor.send(SessionCommand.StopSession(StopReason.USER_STOP))
        runCurrent()
        assertEquals(ConnectionState.IDLE, runtime.currentState)
        assertEquals(1, runtime.flushOnStopCount)
        assertTrue(
            "stopSettingsObservers must run BEFORE stopPlayer",
            runtime.teardownOrder.indexOf("stopSettingsObservers") < runtime.teardownOrder.indexOf("stopPlayer")
        )

        val staleSessionId = runtime.openedSockets.last().sessionId
        actor.send(SessionCommand.WsEvent(WebSocketEvent.SetupComplete(sessionId = staleSessionId, attempt = 1)))
        runCurrent()
        assertEquals(ConnectionState.IDLE, runtime.currentState)
        assertEquals(0, runtime.captureStartCount)
        assertEquals(0, runtime.firstReadyCount)
    }

    @Test
    fun captureFailureOnSetupCompleteTransitionsToErrorWithoutCountingSession() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeSessionRuntime().apply {
            captureStartException = IllegalStateException("AudioRecord init failed")
        }
        val actor = SessionCommandActor(backgroundScope, runtime, actorDispatcher = dispatcher)

        actor.send(SessionCommand.StartSession(defaultStartConfig, startId = 1))
        runCurrent()
        actor.send(SessionCommand.WsEvent(WebSocketEvent.SetupComplete(sessionId = 1L, attempt = 1)))
        runCurrent()

        assertEquals(ConnectionState.ERROR, runtime.currentState)
        assertEquals(ErrorCategory.AUDIO, runtime.currentError)
        assertEquals("Failed AudioRecord must NOT increment todaySessions", 0, runtime.firstReadyCount)
        assertEquals("Failed AudioRecord must NOT start H7 clock", 0, runtime.readyClockStartedCount)
        assertFalse(runtime.stateHistory.any { it.first == ConnectionState.READY })
    }

    @Test
    fun runtimeCaptureErrorAndUnsolicitedWs1000ClosingHandledCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeSessionRuntime()
        val actor = SessionCommandActor(backgroundScope, runtime, actorDispatcher = dispatcher)

        // 1. Mid-session CaptureError -> ERROR(AUDIO)
        actor.send(SessionCommand.StartSession(defaultStartConfig, startId = 1))
        runCurrent()
        actor.send(SessionCommand.WsEvent(WebSocketEvent.SetupComplete(sessionId = 1L, attempt = 1)))
        runCurrent()
        actor.send(SessionCommand.CaptureError(sessionId = 1L, message = "AudioRecord read failed (-3)"))
        runCurrent()
        assertEquals(ConnectionState.ERROR, runtime.currentState)
        assertEquals(ErrorCategory.AUDIO, runtime.currentError)

        // 2. Unsolicited server WS 1000 close -> logs diagnostic and transitions cleanly to IDLE
        actor.send(SessionCommand.StartSession(defaultStartConfig, startId = 2))
        runCurrent()
        val s2 = runtime.openedSockets.last().sessionId
        actor.send(SessionCommand.WsEvent(WebSocketEvent.SetupComplete(sessionId = s2, attempt = 1)))
        runCurrent()
        actor.send(SessionCommand.WsEvent(WebSocketEvent.Closing(sessionId = s2, attempt = 1, wsCode = 1000, reason = "Session limit")))
        runCurrent()
        assertEquals(ConnectionState.IDLE, runtime.currentState)
        assertTrue(runtime.diagnostics.any { it.second == "NETWORK" && it.third.contains("1000") })
    }

    @Test
    fun cancellationExceptionDuringStartupIsRethrownNotSwallowedAsError() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeSessionRuntime().apply {
            startPlayerException = CancellationException("Parent scope cancelled")
        }
        val actor = SessionCommandActor(backgroundScope, runtime, actorDispatcher = dispatcher)

        actor.send(SessionCommand.StartSession(defaultStartConfig, startId = 1))
        runCurrent()

        assertTrue("Actor loopJob should terminate on CancellationException", actor.loopJob.isCancelled)
        assertFalse("CancellationException must not transition to ERROR", runtime.currentState == ConnectionState.ERROR)
    }

    @Test
    fun mediaProjectionOnStopFlushesAndReturnsToIdle() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeSessionRuntime()
        val actor = SessionCommandActor(backgroundScope, runtime, actorDispatcher = dispatcher)

        actor.send(SessionCommand.StartSession(defaultStartConfig))
        runCurrent()
        actor.send(SessionCommand.WsEvent(WebSocketEvent.SetupComplete(sessionId = 1L, attempt = 1)))
        runCurrent()
        assertEquals(ConnectionState.READY, runtime.currentState)
        assertEquals(1, runtime.captureStartCount)
        assertEquals(1, runtime.firstReadyCount)

        actor.send(SessionCommand.StopSession(StopReason.MEDIA_PROJECTION_STOP))
        runCurrent()
        assertEquals(ConnectionState.IDLE, runtime.currentState)
        assertEquals(1, runtime.flushOnStopCount)
        assertEquals(1, runtime.projectionStopCount)
        assertEquals(1, runtime.serviceStopCount)
        assertNull(runtime.currentActiveModel)
    }

    @Test
    fun h1_03_and_h6_01_integratedActorWithDailyStatsAndConcurrentBurstFifo() = runTest {
        val zone = ZoneId.of("UTC")
        var wallMs = LocalDateTime.of(2026, 12, 25, 14, 0, 0).atZone(zone).toInstant().toEpochMilli()
        var monoMs = 1_000L

        val statsStore = InMemoryDailyStatsStore()
        val statsManager = DailyStatsManager(
            store = statsStore,
            wallClockMs = { wallMs },
            monoClockMs = { monoMs },
            zoneId = zone
        )
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeSessionRuntime(dailyStats = statsManager)
        val actor = SessionCommandActor(
            parentScope = backgroundScope,
            runtime = runtime,
            actorDispatcher = dispatcher,
            wallClockMs = { wallMs }
        )

        val selectedModelFlow = MutableStateFlow(AppConstants.MODEL_GEMINI_4_LIVE_TRANSLATE)
        val pendingFlow = DubbingSessionRepository.pendingModelSwitchFlow(selectedModelFlow)

        // Attempt 1 fails HTTP 403 -> todaySessions stays 0
        actor.send(SessionCommand.StartSession(defaultStartConfig, startId = 1))
        runCurrent()
        val s1 = runtime.openedSockets.last().sessionId
        actor.send(SessionCommand.WsEvent(WebSocketEvent.Failure(s1, 1, httpCode = 403, wsCode = null, jsonStatus = null, message = "Forbidden", isNetworkError = true)))
        runCurrent()
        assertEquals(0, statsManager.stats.value.todaySessions)

        // Attempt 2 reaches READY on gemini-4-live-translate -> todaySessions = 1
        actor.send(SessionCommand.StartSession(defaultStartConfig, startId = 2))
        runCurrent()
        val s2 = runtime.openedSockets.last().sessionId
        actor.send(SessionCommand.WsEvent(WebSocketEvent.SetupComplete(s2, 1)))
        runCurrent()
        assertEquals(1, statsManager.stats.value.todaySessions)

        // Active for 30s, switch selectedModel mid-session -> pendingModelSwitch = true
        wallMs += 30_000L
        monoMs += 30_000L
        selectedModelFlow.value = AppConstants.MODEL_GEMINI_3_5_LIVE_TRANSLATE_PREVIEW
        assertTrue(pendingFlow.first())

        // H1-03: Concurrent burst of 2 rapid target switches without intervening runCurrent()
        val j1 = launch { actor.send(SessionCommand.SwitchTarget("es", "", "Puck", "AQ.ValidKey123")) }
        val j2 = launch { actor.send(SessionCommand.SwitchTarget("ja", "", "Puck", "AQ.ValidKey123")) }
        j1.join()
        j2.join()
        runCurrent()

        // Must stay pinned to gemini-4-live-translate across language reconnect, keep pendingModelSwitch = true, and preserve 30s H7
        assertEquals(ConnectionState.RECONNECTING, runtime.currentState)
        assertEquals(AppConstants.MODEL_GEMINI_4_LIVE_TRANSLATE, runtime.openedSockets.last().model)
        assertEquals("ja", runtime.openedSockets.last().targetLang)
        assertTrue(pendingFlow.first())
        assertEquals(30L, statsStore.read()!!.todaySeconds)

        // Attempt 3 of same session reaches READY -> todaySessions MUST stay 1
        val latestAttempt = runtime.openedSockets.last().attempt
        actor.send(SessionCommand.WsEvent(WebSocketEvent.SetupComplete(s2, latestAttempt)))
        runCurrent()
        assertEquals(1, statsManager.stats.value.todaySessions)
        assertTrue(pendingFlow.first())

        // 15s more -> mid-session 429 -> persists quota429At and total 45s
        wallMs += 15_000L
        monoMs += 15_000L
        actor.send(SessionCommand.WsEvent(WebSocketEvent.ApiError(s2, latestAttempt, 429, "RESOURCE_EXHAUSTED", "Quota")))
        runCurrent()
        assertEquals(ConnectionState.ERROR, runtime.currentState)
        assertEquals(wallMs, statsManager.stats.value.lastQuotaHitEpochMs)
        assertEquals(45L, statsStore.read()!!.todaySeconds)

        // Next user Start picks up the newly selected model (gemini-3.5-live-translate-preview), clears pendingModelSwitch & 429, todaySessions = 2
        actor.send(
            SessionCommand.StartSession(
                defaultStartConfig.copy(selectedModel = selectedModelFlow.value),
                startId = 3
            )
        )
        runCurrent()
        val s3 = runtime.openedSockets.last().sessionId
        assertEquals(AppConstants.MODEL_GEMINI_3_5_LIVE_TRANSLATE_PREVIEW, runtime.openedSockets.last().model)
        assertFalse(pendingFlow.first())

        actor.send(SessionCommand.WsEvent(WebSocketEvent.SetupComplete(s3, 1)))
        runCurrent()
        assertEquals(2, statsManager.stats.value.todaySessions)
        assertNull(statsManager.stats.value.lastQuotaHitEpochMs)
    }

    @Test
    fun h1_02_pendingModelSwitchDerivedAndClearsOnRevertOrStop() = runTest {
        val selectedModelFlow = MutableStateFlow(AppConstants.MODEL_GEMINI_4_LIVE_TRANSLATE)
        val pendingFlow = DubbingSessionRepository.pendingModelSwitchFlow(selectedModelFlow)

        assertFalse(pendingFlow.first())

        DubbingSessionRepository.updateSessionState(
            state = ConnectionState.READY,
            errorCategory = ErrorCategory.NONE,
            activeModel = AppConstants.MODEL_GEMINI_4_LIVE_TRANSLATE
        )
        assertFalse(pendingFlow.first())

        selectedModelFlow.value = AppConstants.MODEL_GEMINI_3_5_LIVE_TRANSLATE_PREVIEW
        assertTrue(pendingFlow.first())

        selectedModelFlow.value = AppConstants.MODEL_GEMINI_4_LIVE_TRANSLATE
        assertFalse(pendingFlow.first())

        selectedModelFlow.value = AppConstants.MODEL_GEMINI_3_5_LIVE_TRANSLATE_PREVIEW
        assertTrue(pendingFlow.first())
        DubbingSessionRepository.resetSession()
        assertFalse(pendingFlow.first())
    }

    @Test
    fun errorToIdleOnlyWhenInErrorState() {
        DubbingSessionRepository.updateSessionState(ConnectionState.READY, ErrorCategory.NONE, "gemini-4-live-translate")
        assertFalse("clearError must be no-op while READY", DubbingSessionRepository.clearError())
        assertEquals(ConnectionState.READY, DubbingSessionRepository.connectionState.value)

        DubbingSessionRepository.updateSessionState(ConnectionState.ERROR, ErrorCategory.AUTH, null)
        assertTrue(DubbingSessionRepository.clearError())
        assertEquals(ConnectionState.IDLE, DubbingSessionRepository.connectionState.value)
        assertEquals(ErrorCategory.NONE, DubbingSessionRepository.lastErrorCategory.value)

        assertFalse("clearError must be no-op while IDLE", DubbingSessionRepository.clearError())
    }

    @Test
    fun setupDeadline8sTimeoutAndPeriodic60sCheckpoint() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeSessionRuntime()
        val actor = SessionCommandActor(
            parentScope = backgroundScope,
            runtime = runtime,
            actorDispatcher = dispatcher,
            setupTimeoutMs = 8_000L,
            checkpointIntervalMs = 60_000L
        )

        actor.send(SessionCommand.StartSession(defaultStartConfig))
        runCurrent()
        advanceTimeBy(7_999L)
        runCurrent()
        assertEquals(ConnectionState.CONNECTING, runtime.currentState)

        advanceTimeBy(2L)
        runCurrent()
        assertEquals(ConnectionState.ERROR, runtime.currentState)
        assertEquals(ErrorCategory.NETWORK, runtime.currentError)
        assertEquals(1, runtime.serviceStopCount)

        actor.send(SessionCommand.StartSession(defaultStartConfig))
        runCurrent()
        val newSessionId = runtime.openedSockets.last().sessionId
        actor.send(SessionCommand.WsEvent(WebSocketEvent.SetupComplete(newSessionId, 1)))
        runCurrent()
        assertEquals(ConnectionState.READY, runtime.currentState)

        advanceTimeBy(125_000L)
        runCurrent()
        assertEquals(2, runtime.checkpointCount)
    }

    @Test
    fun fatalCircuitBreaker429AuthAnd1007StopImmediatelyWithZeroRetries() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeSessionRuntime()
        val actor = SessionCommandActor(
            parentScope = backgroundScope,
            runtime = runtime,
            actorDispatcher = dispatcher,
            wallClockMs = { 1_766_666_000_000L }
        )

        actor.send(SessionCommand.StartSession(defaultStartConfig))
        runCurrent()
        val s1 = runtime.openedSockets.last().sessionId
        actor.send(
            SessionCommand.WsEvent(
                WebSocketEvent.ApiError(s1, 1, httpCode = 429, jsonStatus = "RESOURCE_EXHAUSTED", message = "Quota")
            )
        )
        runCurrent()
        assertEquals(ConnectionState.ERROR, runtime.currentState)
        assertEquals(ErrorCategory.QUOTA_429, runtime.currentError)
        assertEquals(listOf(1_766_666_000_000L), runtime.quota429Timestamps)
        assertEquals(1, runtime.openedSockets.size)

        actor.send(SessionCommand.StartSession(defaultStartConfig))
        runCurrent()
        val s2 = runtime.openedSockets.last().sessionId
        actor.send(
            SessionCommand.WsEvent(
                WebSocketEvent.Failure(s2, 1, httpCode = 403, wsCode = null, jsonStatus = null, message = "Forbidden", isNetworkError = true)
            )
        )
        runCurrent()
        assertEquals(ConnectionState.ERROR, runtime.currentState)
        assertEquals(ErrorCategory.AUTH, runtime.currentError)
        assertEquals(2, runtime.openedSockets.size)

        actor.send(SessionCommand.StartSession(defaultStartConfig))
        runCurrent()
        val s3 = runtime.openedSockets.last().sessionId
        actor.send(SessionCommand.WsEvent(WebSocketEvent.Closing(s3, 1, wsCode = 1007, reason = "Unsupported")))
        runCurrent()
        assertEquals(ConnectionState.ERROR, runtime.currentState)
        assertEquals(ErrorCategory.PROTOCOL_1007, runtime.currentError)
        assertEquals(3, runtime.openedSockets.size)

        advanceUntilIdle()
    }

    @Test
    fun policy1A_initialScreenRoutingPermissionsAndApiKeyPreFlight() {
        assertEquals(
            AppConstants.SCREEN_SETTINGS,
            com.alad.app.MainActivity.resolveInitialScreen(AppConstants.SCREEN_SETTINGS)
        )
        assertEquals(
            AppConstants.SCREEN_MAIN,
            com.alad.app.MainActivity.resolveInitialScreen(AppConstants.SCREEN_MAIN)
        )
        assertNull(com.alad.app.MainActivity.resolveInitialScreen(null))
        assertNull(com.alad.app.MainActivity.resolveInitialScreen("UNKNOWN"))

        // API 32 requires RECORD_AUDIO only; API 33+ adds POST_NOTIFICATIONS
        assertEquals(listOf(Manifest.permission.RECORD_AUDIO), StartCoordinator.requiredPermissions(sdkInt = 32))
        assertEquals(
            listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS),
            StartCoordinator.requiredPermissions(sdkInt = 33)
        )

        assertFalse(AppConstants.isValidApiKey(""))
        assertFalse(AppConstants.isValidApiKey("   "))
        assertTrue(AppConstants.isValidApiKey("AQ.TestValidKey"))
    }

    @Test
    fun ac1_s2sLazyPlayerInitHotUpdateAndDeterministicTeardown() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val runtime = FakeSessionRuntime()
        val actor = SessionCommandActor(backgroundScope, runtime, actorDispatcher = dispatcher)

        // 1. Start S2S in MODE_SUBTITLE_ONLY -> player NOT started initially
        val subtitleOnlyS2s = defaultStartConfig.copy(dubbingMode = UserPreferencesRepository.MODE_SUBTITLE_ONLY)
        actor.send(SessionCommand.StartSession(subtitleOnlyS2s, startId = 1))
        runCurrent()
        assertEquals(0, runtime.playerStartCount)

        // Competing start while S2S is running -> MUST be ignored
        actor.send(SessionCommand.StartSession(defaultStartConfig, startId = 2))
        runCurrent()
        assertEquals(1, runtime.openedSockets.size)

        // Reach S2S READY, then switch dubbingMode -> HYBRID mid-session -> lazy-init AudioPlayerManager!
        actor.send(SessionCommand.WsEvent(WebSocketEvent.SetupComplete(sessionId = 1L, attempt = 1)))
        runCurrent()
        actor.send(SessionCommand.UpdateDubbingMode(UserPreferencesRepository.MODE_HYBRID, "Puck"))
        runCurrent()
        assertEquals("Lazy AudioPlayerManager must initialize when leaving SUBTITLE_ONLY", 1, runtime.playerStartCount)
        assertEquals(false, runtime.playerSubtitleOnlyStates.last())

        // Live hot-toggle GTCRN & EQ -> zero WS close
        val wsClosesBefore = runtime.wsCloseCount
        actor.send(SessionCommand.HotUpdateAudioConfig(inputBgmFilterEnabled = true, voiceClarityEqEnabled = false))
        runCurrent()
        assertEquals(wsClosesBefore, runtime.wsCloseCount)

        // Stop S2S -> verify deterministic teardown ordering
        runtime.teardownOrder.clear()
        actor.send(SessionCommand.StopSession(StopReason.USER_STOP))
        runCurrent()
        assertEquals(ConnectionState.IDLE, runtime.currentState)
        val expectedOrder = listOf(
            "stopSettingsObservers",
            "stopCapture",
            "closeWebSocket",
            "releaseGtcrn",
            "stopPlayer",
            "stopMediaProjection",
            "flushStatsOnStop"
        )
        assertEquals(expectedOrder, runtime.teardownOrder)
    }

    @Test
    fun b5_serviceStopStartIdResolutionAndRapidRestart() = runTest {
        // P0-1: ACTION_START(9) -> ACTION_STOP(10) must pass latestDeliveredStartId=10 to stopSelfResult()
        assertEquals(
            10,
            AudioDubbingForegroundService.resolveStopStartIdToUse(
                requestStartId = 9,
                activeSessionStartId = 9,
                isStartPendingOrActiveOnMain = false,
                latestDeliveredStartId = 10
            )
        )

        // P0-1 / fatal error with no ACTION_STOP: activeSessionStartId=9, latestDeliveredStartId=9 -> stops with 9
        assertEquals(
            9,
            AudioDubbingForegroundService.resolveStopStartIdToUse(
                requestStartId = 9,
                activeSessionStartId = 9,
                isStartPendingOrActiveOnMain = true,
                latestDeliveredStartId = 9
            )
        )

        // P0-3: Rapid Start(9) -> Stop(10) -> Start(11) supersedes stop(9) -> must NOT stop new session 11
        assertNull(
            AudioDubbingForegroundService.resolveStopStartIdToUse(
                requestStartId = 9,
                activeSessionStartId = 11,
                isStartPendingOrActiveOnMain = true,
                latestDeliveredStartId = 11
            )
        )

        // Cold ACTION_STOP(1) with no active session -> stops with 1
        assertEquals(
            1,
            AudioDubbingForegroundService.resolveStopStartIdToUse(
                requestStartId = 0,
                activeSessionStartId = 0,
                isStartPendingOrActiveOnMain = false,
                latestDeliveredStartId = 1
            )
        )
    }
}

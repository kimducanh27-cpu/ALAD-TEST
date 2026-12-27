package com.alad.app.core.service

import com.alad.app.core.config.AppConstants
import com.alad.app.core.diagnostics.DiagnosticRingBuffer
import com.alad.app.core.model.ConnectionState
import com.alad.app.core.model.ErrorCategory
import com.alad.app.core.model.WebSocketEvent
import com.alad.app.data.repository.UserPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class SessionStartConfig(
    val apiKey: String,
    val selectedModel: String,
    val targetLang: String,
    val targetDialect: String,
    val voicePersona: String,
    val dubbingMode: String,
    val bgDuckingMode: String = AppConstants.DEFAULT_BG_DUCKING_MODE,
    val voiceClarityEqEnabled: Boolean = true,
    val inputBgmFilterEnabled: Boolean = false
)

enum class StopReason {
    USER_STOP,
    MEDIA_PROJECTION_STOP
}

sealed class SessionCommand {
    data class BootstrapAndStart(val startId: Int) : SessionCommand()
    data class StartSession(val config: SessionStartConfig, val startId: Int = 0) : SessionCommand()
    data class SwitchTarget(
        val targetLang: String,
        val targetDialect: String,
        val voicePersona: String,
        val apiKey: String
    ) : SessionCommand()

    data class UpdateDubbingMode(
        val dubbingMode: String,
        val voicePersona: String
    ) : SessionCommand()

    data class HotUpdateAudioConfig(
        val bgDuckingMode: String? = null,
        val voiceClarityEqEnabled: Boolean? = null,
        val inputBgmFilterEnabled: Boolean? = null
    ) : SessionCommand()

    data class WsEvent(val event: WebSocketEvent) : SessionCommand()
    data class SetupTimeout(val sessionId: Long, val attempt: Int) : SessionCommand()
    data class CheckpointTick(val sessionId: Long) : SessionCommand()
    data class CaptureError(val sessionId: Long, val message: String) : SessionCommand()
    data class StopSession(val reason: StopReason) : SessionCommand()
}

interface SessionRuntime {
    fun onSessionStateChanged(
        state: ConnectionState,
        errorCategory: ErrorCategory,
        activeSessionModel: String?
    )

    suspend fun loadStartConfig(): SessionStartConfig? = null
    fun isStopPendingForStart(startId: Int): Boolean = false
    fun stopSettingsObservers() {}

    fun clearSubtitles()
    suspend fun ensureCurrentDay()
    suspend fun recordFirstReady()
    suspend fun recordQuota429(nowEpochMs: Long)
    fun onReadyClockStarted()
    suspend fun checkpointStats(pauseClock: Boolean)
    suspend fun flushStatsOnStop()

    fun startPlayerIfNeeded(dubbingMode: String, voicePersona: String)
    fun ensurePlayerStarted(
        dubbingMode: String,
        voicePersona: String,
        config: SessionStartConfig
    ) {
        startPlayerIfNeeded(dubbingMode, voicePersona)
    }

    fun setPlayerSubtitleOnly(subtitleOnly: Boolean) {}

    fun applyHotAudioConfig(
        bgDuckingMode: String? = null,
        voiceClarityEqEnabled: Boolean? = null,
        inputBgmFilterEnabled: Boolean? = null
    ) {}

    suspend fun stopPlayer()
    fun startCapture()
    fun stopCapture()
    fun releaseGtcrn() {}

    fun openWebSocket(
        sessionId: Long,
        attempt: Int,
        apiKey: String,
        activeSessionModel: String,
        targetLang: String,
        targetDialect: String,
        voicePersona: String
    )

    fun closeWebSocket(code: Int, reason: String)

    fun stopMediaProjection()
    fun stopMediaProjectionForStart(startId: Int) {
        stopMediaProjection()
    }
    fun requestServiceStop(startId: Int)
    fun logDiagnostic(level: String, category: String, message: String, activeApiKey: String)
}

/**
 * Serialized FIFO session actor (Domain 3) enforcing:
 * - Single active S2S session at a time (ignoring duplicate/competing starts while running).
 * - Lazy-init AudioPlayerManager when leaving MODE_SUBTITLE_ONLY mid-session.
 * - Live hot-apply for GTCRN, EQ, and Ducking without WebSocket disconnect.
 * - Deterministic teardown order.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionCommandActor(
    private val parentScope: CoroutineScope,
    private val runtime: SessionRuntime,
    private val actorDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val wallClockMs: () -> Long = { System.currentTimeMillis() },
    private val setupTimeoutMs: Long = AppConstants.SETUP_TIMEOUT_MS,
    private val checkpointIntervalMs: Long = AppConstants.CHECKPOINT_INTERVAL_MS
) {
    private val commandChannel = Channel<SessionCommand>(Channel.UNLIMITED)

    private var connectionState: ConnectionState = ConnectionState.IDLE
    private var lastErrorCategory: ErrorCategory = ErrorCategory.NONE
    private var currentSessionId: Long = 0L
    private var currentAttempt: Int = 0
    private var currentStartId: Int = 0
    private var hasReachedReady: Boolean = false
    private var activeSessionModel: String? = null
    private var activeTargetLang: String = ""
    private var activeTargetDialect: String = ""
    private var activeApiKey: String = ""
    private var activeConfig: SessionStartConfig? = null

    private var setupTimeoutJob: Job? = null
    private var checkpointLoopJob: Job? = null

    val loopJob: Job = parentScope.launch(actorDispatcher) {
        for (command in commandChannel) {
            processCommand(command)
        }
    }

    fun send(command: SessionCommand) {
        commandChannel.trySend(command)
    }

    fun close() {
        cancelTimers()
        commandChannel.close()
    }

    private suspend fun processCommand(command: SessionCommand) {
        when (command) {
            is SessionCommand.BootstrapAndStart -> handleBootstrapAndStart(command.startId)
            is SessionCommand.StartSession -> handleStart(command.config, command.startId)
            is SessionCommand.SwitchTarget -> handleSwitchTarget(command)
            is SessionCommand.UpdateDubbingMode -> handleUpdateDubbingMode(command)
            is SessionCommand.HotUpdateAudioConfig -> handleHotUpdateAudioConfig(command)
            is SessionCommand.WsEvent -> handleWsEvent(command.event)
            is SessionCommand.SetupTimeout -> handleSetupTimeout(command.sessionId, command.attempt)
            is SessionCommand.CheckpointTick -> handleCheckpointTick(command.sessionId)
            is SessionCommand.CaptureError -> handleCaptureError(command.sessionId, command.message)
            is SessionCommand.StopSession -> handleStop(command.reason)
        }
    }

    private suspend fun handleBootstrapAndStart(startId: Int) {
        if (connectionState.isRunning) {
            return
        }
        currentStartId = startId
        if (runtime.isStopPendingForStart(startId)) {
            handleStop(StopReason.USER_STOP)
            return
        }

        val config = try {
            runtime.loadStartConfig()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            failSession(
                category = ErrorCategory.AUDIO,
                logMessage = "Bootstrap failed: ${e.message ?: e::class.java.simpleName}"
            )
            return
        }

        if (config == null || runtime.isStopPendingForStart(startId)) {
            handleStop(StopReason.USER_STOP)
            return
        }

        handleStart(config, startId)
    }

    private suspend fun handleStart(config: SessionStartConfig, startId: Int) {
        if (connectionState.isRunning) {
            return
        }

        currentSessionId += 1L
        currentAttempt = 1
        currentStartId = startId
        hasReachedReady = false
        activeTargetLang = config.targetLang
        activeTargetDialect = config.targetDialect
        activeApiKey = config.apiKey
        activeConfig = config

        startS2sSession(config)
    }

    private suspend fun startS2sSession(config: SessionStartConfig) {
        val resolvedModel = AppConstants.resolveGeminiLiveModel(config.selectedModel)
        activeSessionModel = resolvedModel
        transition(ConnectionState.CONNECTING, ErrorCategory.NONE, resolvedModel)
        runtime.clearSubtitles()

        try {
            runtime.ensureCurrentDay()
            if (config.dubbingMode != UserPreferencesRepository.MODE_SUBTITLE_ONLY) {
                runtime.ensurePlayerStarted(config.dubbingMode, config.voicePersona, config)
            }
            runtime.applyHotAudioConfig(
                bgDuckingMode = config.bgDuckingMode,
                voiceClarityEqEnabled = config.voiceClarityEqEnabled,
                inputBgmFilterEnabled = config.inputBgmFilterEnabled
            )
            runtime.openWebSocket(
                sessionId = currentSessionId,
                attempt = currentAttempt,
                apiKey = config.apiKey,
                activeSessionModel = resolvedModel,
                targetLang = config.targetLang,
                targetDialect = config.targetDialect,
                voicePersona = config.voicePersona
            )
            armSetupTimeout(currentSessionId, currentAttempt)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            failSession(
                category = ErrorCategory.AUDIO,
                logMessage = "Startup failed: ${e.message ?: e::class.java.simpleName}"
            )
        }
    }

    private suspend fun handleUpdateDubbingMode(cmd: SessionCommand.UpdateDubbingMode) {
        if (!connectionState.isRunning) return
        val cfg = activeConfig?.copy(dubbingMode = cmd.dubbingMode, voicePersona = cmd.voicePersona)
        activeConfig = cfg
        if (cmd.dubbingMode == UserPreferencesRepository.MODE_SUBTITLE_ONLY) {
            runtime.setPlayerSubtitleOnly(true)
        } else {
            if (cfg != null) {
                try {
                    runtime.ensurePlayerStarted(cmd.dubbingMode, cmd.voicePersona, cfg)
                    runtime.setPlayerSubtitleOnly(false)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    runtime.logDiagnostic(
                        "E",
                        ErrorCategory.AUDIO.wireName,
                        "Lazy AudioPlayerManager init failed: ${e.message ?: e::class.java.simpleName}",
                        activeApiKey
                    )
                }
            }
        }
    }

    private suspend fun handleHotUpdateAudioConfig(cmd: SessionCommand.HotUpdateAudioConfig) {
        if (!connectionState.isRunning) return
        val currentCfg = activeConfig
        if (currentCfg != null) {
            activeConfig = currentCfg.copy(
                bgDuckingMode = cmd.bgDuckingMode ?: currentCfg.bgDuckingMode,
                voiceClarityEqEnabled = cmd.voiceClarityEqEnabled ?: currentCfg.voiceClarityEqEnabled,
                inputBgmFilterEnabled = cmd.inputBgmFilterEnabled ?: currentCfg.inputBgmFilterEnabled
            )
        }

        // Zero WS disconnect on live audio config update
        runtime.applyHotAudioConfig(
            bgDuckingMode = cmd.bgDuckingMode,
            voiceClarityEqEnabled = cmd.voiceClarityEqEnabled,
            inputBgmFilterEnabled = cmd.inputBgmFilterEnabled
        )
    }

    private suspend fun handleSwitchTarget(cmd: SessionCommand.SwitchTarget) {
        if (!connectionState.isRunning) return
        val pinnedModel = activeSessionModel ?: return
        if (cmd.targetLang == activeTargetLang && cmd.targetDialect == activeTargetDialect) return

        activeTargetLang = cmd.targetLang
        activeTargetDialect = cmd.targetDialect
        activeApiKey = cmd.apiKey
        activeConfig = activeConfig?.copy(
            targetLang = cmd.targetLang,
            targetDialect = cmd.targetDialect,
            voicePersona = cmd.voicePersona,
            apiKey = cmd.apiKey
        )

        cancelSetupTimeout()
        runtime.stopCapture()
        if (connectionState == ConnectionState.READY) {
            try {
                runtime.checkpointStats(pauseClock = true)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            }
        }
        runtime.clearSubtitles()
        runtime.closeWebSocket(1000, "Target language changed")

        currentAttempt += 1
        transition(ConnectionState.RECONNECTING, ErrorCategory.NONE, pinnedModel)

        try {
            runtime.openWebSocket(
                sessionId = currentSessionId,
                attempt = currentAttempt,
                apiKey = cmd.apiKey,
                activeSessionModel = pinnedModel,
                targetLang = cmd.targetLang,
                targetDialect = cmd.targetDialect,
                voicePersona = cmd.voicePersona
            )
            armSetupTimeout(currentSessionId, currentAttempt)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            failSession(
                category = ErrorCategory.NETWORK,
                logMessage = "Reconnect failed: ${e.message ?: e::class.java.simpleName}"
            )
        }
    }

    private suspend fun handleWsEvent(event: WebSocketEvent) {
        if (!connectionState.isRunning) return
        if (event.sessionId != currentSessionId || event.attempt != currentAttempt) {
            return
        }

        when (event) {
            is WebSocketEvent.Connected -> {
                runtime.logDiagnostic("I", "SYSTEM", "WebSocket transport opened", activeApiKey)
            }

            is WebSocketEvent.SetupComplete -> {
                if (connectionState != ConnectionState.CONNECTING &&
                    connectionState != ConnectionState.RECONNECTING
                ) return

                cancelSetupTimeout()

                try {
                    runtime.startCapture()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    failSession(
                        category = ErrorCategory.AUDIO,
                        logMessage = "AudioCapture start failed: ${e.message ?: e::class.java.simpleName}"
                    )
                    return
                }

                val pinnedModel = activeSessionModel
                transition(ConnectionState.READY, ErrorCategory.NONE, pinnedModel)
                runtime.onReadyClockStarted()
                ensureCheckpointLoop(currentSessionId)

                if (!hasReachedReady) {
                    hasReachedReady = true
                    try {
                        runtime.recordFirstReady()
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                    }
                }
            }

            is WebSocketEvent.Closing -> {
                val category = DiagnosticRingBuffer.mapErrorCategory(
                    wsCode = event.wsCode,
                    isNetworkError = event.wsCode != 1000
                )
                if (category == ErrorCategory.NONE) {
                    runtime.logDiagnostic(
                        "I",
                        "NETWORK",
                        "Server closed session (${event.wsCode}): ${event.reason.ifEmpty { "normal" }}",
                        activeApiKey
                    )
                    handleStop(StopReason.USER_STOP)
                } else {
                    failSession(
                        category = category,
                        logMessage = "WS closing (${event.wsCode}): ${event.reason}"
                    )
                }
            }

            is WebSocketEvent.ApiError -> {
                val category = DiagnosticRingBuffer.mapErrorCategory(
                    httpCode = event.httpCode,
                    jsonStatus = event.jsonStatus,
                    isNetworkError = true
                )
                failSession(
                    category = category,
                    logMessage = "API error (${event.httpCode ?: event.jsonStatus ?: "unknown"}): ${event.message}"
                )
            }

            is WebSocketEvent.Failure -> {
                val category = DiagnosticRingBuffer.mapErrorCategory(
                    httpCode = event.httpCode,
                    wsCode = event.wsCode,
                    jsonStatus = event.jsonStatus,
                    isNetworkError = event.isNetworkError || (event.httpCode == null && event.wsCode == null)
                )
                failSession(
                    category = category,
                    logMessage = "WS failure (http=${event.httpCode} ws=${event.wsCode}): ${event.message}"
                )
            }

            is WebSocketEvent.GoAway -> {
                runtime.logDiagnostic(
                    "W",
                    "SYSTEM",
                    "Server goAway received (timeLeft=${event.timeLeft ?: "unknown"})",
                    activeApiKey
                )
            }
        }
    }

    private suspend fun handleSetupTimeout(sessionId: Long, attempt: Int) {
        if (!connectionState.isRunning) return
        if (sessionId != currentSessionId || attempt != currentAttempt) return
        if (connectionState != ConnectionState.CONNECTING && connectionState != ConnectionState.RECONNECTING) return

        failSession(
            category = ErrorCategory.NETWORK,
            logMessage = "Setup deadline exceeded (${setupTimeoutMs}ms)"
        )
    }

    private suspend fun handleCheckpointTick(sessionId: Long) {
        if (sessionId != currentSessionId || connectionState != ConnectionState.READY) return
        try {
            runtime.checkpointStats(pauseClock = false)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
        }
    }

    private suspend fun handleCaptureError(sessionId: Long, message: String) {
        if (!connectionState.isRunning || sessionId != currentSessionId) return
        failSession(category = ErrorCategory.AUDIO, logMessage = message)
    }

    private suspend fun handleStop(reason: StopReason) {
        val wasRunning = connectionState.isRunning
        val stopStartId = currentStartId

        // Step 1: Invalidate session generation & timers immediately
        currentSessionId += 1L
        currentAttempt = 0
        hasReachedReady = false
        cancelTimers()

        // Step 2: Stop settings observers BEFORE touching player/STREAM_MUSIC
        runtime.stopSettingsObservers()

        // Step 3: Cut audio capture
        runtime.stopCapture()

        // Step 4: Close WebSocket connection
        runtime.closeWebSocket(1000, "Session stopped ($reason)")

        // Step 5: Mark GTCRN closing & release if idle (pin/unpin safe)
        runtime.releaseGtcrn()

        // Steps 6 & 7: Unregister VolumeObserver + stop/release AudioPlayerManager & DynamicsProcessing
        runtime.stopPlayer()

        // Step 8: Release MediaProjection (no-op if superseded by newer startId)
        runtime.stopMediaProjectionForStart(stopStartId)

        // Step 9: Flush stats
        if (wasRunning) {
            try {
                runtime.flushStatsOnStop()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            }
        }

        // Step 10: Clear subtitles, reset state, stop service
        runtime.clearSubtitles()
        activeSessionModel = null
        activeTargetLang = ""
        activeTargetDialect = ""
        activeConfig = null
        transition(ConnectionState.IDLE, ErrorCategory.NONE, null)
        runtime.requestServiceStop(stopStartId)
    }

    private suspend fun failSession(category: ErrorCategory, logMessage: String) {
        val stopStartId = currentStartId

        // Step 1: Invalidate generation immediately (circuit breaker: retryCount == 0)
        currentSessionId += 1L
        currentAttempt = 0
        hasReachedReady = false
        cancelTimers()

        runtime.logDiagnostic("E", category.wireName, logMessage, activeApiKey)

        if (category == ErrorCategory.QUOTA_429) {
            try {
                runtime.recordQuota429(wallClockMs())
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            }
        }

        // Teardown sequence
        runtime.stopSettingsObservers()
        runtime.stopCapture()
        runtime.closeWebSocket(1000, "Fatal error (${category.wireName})")
        runtime.releaseGtcrn()
        runtime.stopPlayer()
        runtime.stopMediaProjectionForStart(stopStartId)
        try {
            runtime.flushStatsOnStop()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
        }

        activeSessionModel = null
        activeTargetLang = ""
        activeTargetDialect = ""
        activeConfig = null
        transition(ConnectionState.ERROR, category, null)
        runtime.requestServiceStop(stopStartId)
    }

    private fun transition(state: ConnectionState, errorCategory: ErrorCategory, model: String?) {
        connectionState = state
        lastErrorCategory = errorCategory
        runtime.onSessionStateChanged(state, errorCategory, model)
    }

    private fun armSetupTimeout(sessionId: Long, attempt: Int) {
        cancelSetupTimeout()
        setupTimeoutJob = parentScope.launch(actorDispatcher) {
            delay(setupTimeoutMs)
            commandChannel.trySend(SessionCommand.SetupTimeout(sessionId, attempt))
        }
    }

    private fun cancelSetupTimeout() {
        setupTimeoutJob?.cancel()
        setupTimeoutJob = null
    }

    private fun ensureCheckpointLoop(sessionId: Long) {
        if (checkpointLoopJob?.isActive == true) return
        checkpointLoopJob = parentScope.launch(actorDispatcher) {
            while (true) {
                delay(checkpointIntervalMs)
                commandChannel.trySend(SessionCommand.CheckpointTick(sessionId))
            }
        }
    }

    private fun cancelTimers() {
        cancelSetupTimeout()
        checkpointLoopJob?.cancel()
        checkpointLoopJob = null
    }
}

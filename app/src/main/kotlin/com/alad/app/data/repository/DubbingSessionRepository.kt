package com.alad.app.data.repository

import android.os.SystemClock
import com.alad.app.core.model.ConnectionState
import com.alad.app.core.model.ErrorCategory
import com.alad.app.core.subtitle.RollingSubtitleBuffer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Process-singleton source of truth for real-time dubbing session state.
 * Active-session ConnectionState transitions are driven by AudioDubbingForegroundService's
 * serialized SessionCommandActor (Domain 3). Idle-only clearError() is safe from UI/Rollover.
 */
object DubbingSessionRepository {

    private val stateLock = Any()
    private val subtitleLock = Any()

    private val translatedBuffer = RollingSubtitleBuffer()
    private val sourceBuffer = RollingSubtitleBuffer()

    internal var monoClockMs: () -> Long = {
        val elapsed = runCatching { SystemClock.elapsedRealtime() }.getOrDefault(0L)
        if (elapsed > 0L) elapsed else System.nanoTime() / 1_000_000L
    }

    private val _connectionState = MutableStateFlow(ConnectionState.IDLE)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _isDubbingRunning = MutableStateFlow(false)
    val isDubbingRunning: StateFlow<Boolean> = _isDubbingRunning.asStateFlow()

    private val _isGeminiReady = MutableStateFlow(false)
    val isGeminiReady: StateFlow<Boolean> = _isGeminiReady.asStateFlow()

    private val _lastErrorCategory = MutableStateFlow(ErrorCategory.NONE)
    val lastErrorCategory: StateFlow<ErrorCategory> = _lastErrorCategory.asStateFlow()

    private val _activeSessionModel = MutableStateFlow<String?>(null)
    val activeSessionModel: StateFlow<String?> = _activeSessionModel.asStateFlow()

    private val _audioAmplitude = MutableStateFlow(0f)
    val audioAmplitude: StateFlow<Float> = _audioAmplitude.asStateFlow()

    // Main stage 42-grapheme rolling subtitles (max 3 rows)
    private val _liveSubtitleText = MutableStateFlow("")
    val liveSubtitleText: StateFlow<String> = _liveSubtitleText.asStateFlow()

    private val _liveSourceSubtitleText = MutableStateFlow("")
    val liveSourceSubtitleText: StateFlow<String> = _liveSourceSubtitleText.asStateFlow()

    // Floating overlay 32-grapheme rolling subtitles (max 3 rows)
    private val _overlaySubtitleText = MutableStateFlow("")
    val overlaySubtitleText: StateFlow<String> = _overlaySubtitleText.asStateFlow()

    private val _overlaySourceSubtitleText = MutableStateFlow("")
    val overlaySourceSubtitleText: StateFlow<String> = _overlaySourceSubtitleText.asStateFlow()

    private val _isSubtitleOverlayVisible = MutableStateFlow(true)
    val isSubtitleOverlayVisible: StateFlow<Boolean> = _isSubtitleOverlayVisible.asStateFlow()

    // Real-time audio mixer session controls
    private val _dubbingVolume = MutableStateFlow(1.0f)
    val dubbingVolume: StateFlow<Float> = _dubbingVolume.asStateFlow()

    private val _isDubbingMuted = MutableStateFlow(false)
    val isDubbingMuted: StateFlow<Boolean> = _isDubbingMuted.asStateFlow()

    private val _originalVolumeRatio = MutableStateFlow(0.30f)
    val originalVolumeRatio: StateFlow<Float> = _originalVolumeRatio.asStateFlow()

    private val _isOriginalMuted = MutableStateFlow(false)
    val isOriginalMuted: StateFlow<Boolean> = _isOriginalMuted.asStateFlow()

    private val _showDualSubtitles = MutableStateFlow(true)
    val showDualSubtitles: StateFlow<Boolean> = _showDualSubtitles.asStateFlow()

    // S2S G2 RAM-only StateFlows
    private val _isAiSpeakingDucking = MutableStateFlow(false)
    val isAiSpeakingDucking: StateFlow<Boolean> = _isAiSpeakingDucking.asStateFlow()

    private val _captureSilenceWarning = MutableStateFlow(false)
    val captureSilenceWarning: StateFlow<Boolean> = _captureSilenceWarning.asStateFlow()

    val isCapturingFlow: Flow<Boolean> = isDubbingRunning

    fun isCapturingState(running: Boolean = _isDubbingRunning.value): Boolean {
        return running
    }

    fun pendingModelSwitchFlow(selectedModelFlow: Flow<String>): Flow<Boolean> {
        return combine(
            isDubbingRunning,
            activeSessionModel,
            selectedModelFlow
        ) { running, activeModel, selectedModel ->
            running && activeModel != null && selectedModel != activeModel
        }.distinctUntilChanged()
    }

    fun updateSessionState(
        state: ConnectionState,
        errorCategory: ErrorCategory = _lastErrorCategory.value,
        activeModel: String? = _activeSessionModel.value
    ) {
        synchronized(stateLock) {
            _lastErrorCategory.value = errorCategory
            _activeSessionModel.value = activeModel
            applyConnectionStateLocked(state)
            if (!state.isRunning) {
                _audioAmplitude.value = 0f
                _isAiSpeakingDucking.value = false
                _captureSilenceWarning.value = false
            }
        }
    }

    /**
     * Idle-only error dismissal (STATE_CONCURRENCY_CONTRACT.md §4.4 & §5.2).
     * Strict no-op unless connectionState == ERROR.
     */
    fun clearError(): Boolean {
        synchronized(stateLock) {
            if (_connectionState.value != ConnectionState.ERROR) return false
            _lastErrorCategory.value = ErrorCategory.NONE
            applyConnectionStateLocked(ConnectionState.IDLE)
            return true
        }
    }

    private fun applyConnectionStateLocked(state: ConnectionState) {
        _connectionState.value = state
        _isDubbingRunning.value = state.isRunning
        _isGeminiReady.value = state.isReady
    }

    fun setAudioAmplitude(amplitude: Float) {
        _audioAmplitude.value = amplitude.coerceIn(0f, 1f)
    }

    fun appendSubtitleText(textChunk: String, nowMs: Long = monoClockMs()) {
        if (textChunk.isEmpty()) return
        synchronized(subtitleLock) {
            translatedBuffer.append(textChunk, nowMs)
            _liveSubtitleText.value = translatedBuffer.getText(RollingSubtitleBuffer.SUBTITLE_STAGE_GRAPHEMES)
            _overlaySubtitleText.value = translatedBuffer.getText(RollingSubtitleBuffer.SUBTITLE_OVERLAY_GRAPHEMES)
        }
    }

    fun appendSourceSubtitleText(textChunk: String, nowMs: Long = monoClockMs()) {
        if (textChunk.isEmpty()) return
        synchronized(subtitleLock) {
            sourceBuffer.append(textChunk, nowMs)
            _liveSourceSubtitleText.value = sourceBuffer.getText(RollingSubtitleBuffer.SUBTITLE_STAGE_GRAPHEMES)
            _overlaySourceSubtitleText.value = sourceBuffer.getText(RollingSubtitleBuffer.SUBTITLE_OVERLAY_GRAPHEMES)
        }
    }

    fun clearSubtitle() {
        synchronized(subtitleLock) {
            translatedBuffer.clear()
            sourceBuffer.clear()
            _liveSubtitleText.value = ""
            _liveSourceSubtitleText.value = ""
            _overlaySubtitleText.value = ""
            _overlaySourceSubtitleText.value = ""
        }
    }

    /**
     * Policy 2A: preserve rolling subtitle rows when toggling overlay visibility.
     */
    fun toggleSubtitleOverlayVisibility() {
        _isSubtitleOverlayVisible.value = !_isSubtitleOverlayVisible.value
    }

    /**
     * Policy 2A: preserve rolling subtitle rows when setting overlay visibility.
     */
    fun setSubtitleOverlayVisibility(visible: Boolean) {
        _isSubtitleOverlayVisible.value = visible
    }

    fun setDubbingVolume(volume: Float) {
        _dubbingVolume.value = volume.coerceIn(0f, 1f)
    }

    fun toggleDubbingMute() {
        _isDubbingMuted.value = !_isDubbingMuted.value
    }

    fun setDubbingMuted(muted: Boolean) {
        _isDubbingMuted.value = muted
    }

    fun setOriginalVolumeRatio(ratio: Float) {
        _originalVolumeRatio.value = ratio.coerceIn(0f, 1f)
    }

    fun toggleOriginalMute() {
        _isOriginalMuted.value = !_isOriginalMuted.value
    }

    fun setOriginalMuted(muted: Boolean) {
        _isOriginalMuted.value = muted
    }

    fun setShowDualSubtitles(show: Boolean) {
        _showDualSubtitles.value = show
    }

    fun setAiSpeakingDucking(ducking: Boolean) {
        synchronized(stateLock) {
            _isAiSpeakingDucking.value = _isDubbingRunning.value && ducking
        }
    }

    fun setCaptureSilenceWarning(warning: Boolean) {
        synchronized(stateLock) {
            _captureSilenceWarning.value = warning && isCapturingState()
        }
    }

    fun resetSession() {
        synchronized(stateLock) {
            _lastErrorCategory.value = ErrorCategory.NONE
            _activeSessionModel.value = null
            _audioAmplitude.value = 0f
            _isAiSpeakingDucking.value = false
            _captureSilenceWarning.value = false
            applyConnectionStateLocked(ConnectionState.IDLE)
        }
        clearSubtitle()
    }
}

package com.alad.app.presentation.main

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.alad.app.core.config.AppConstants
import com.alad.app.core.model.ConnectionState
import com.alad.app.core.model.DailyUsageStats
import com.alad.app.core.model.ErrorCategory
import com.alad.app.data.repository.DailyStatsRepository
import com.alad.app.data.repository.DubbingSessionRepository
import com.alad.app.data.repository.UserPreferencesRepository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(private val repository: UserPreferencesRepository) : ViewModel() {

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("MainViewModel", "Unhandled coroutine error", throwable)
    }

    // Decoupled process-singleton session state
    val connectionState: StateFlow<ConnectionState> = DubbingSessionRepository.connectionState
    val lastErrorCategory: StateFlow<ErrorCategory> = DubbingSessionRepository.lastErrorCategory
    val audioAmplitude: StateFlow<Float> = DubbingSessionRepository.audioAmplitude
    val liveSubtitleText: StateFlow<String> = DubbingSessionRepository.liveSubtitleText
    val liveSourceSubtitleText: StateFlow<String> = DubbingSessionRepository.liveSourceSubtitleText

    // S2S G2 RAM session flows
    val isAiSpeakingDucking: StateFlow<Boolean> = DubbingSessionRepository.isAiSpeakingDucking
    val captureSilenceWarning: StateFlow<Boolean> = DubbingSessionRepository.captureSilenceWarning
    val isCapturing: StateFlow<Boolean> = DubbingSessionRepository.isCapturingFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    // Audio Mixer State
    val dubbingVolume: StateFlow<Float> = DubbingSessionRepository.dubbingVolume
    val isDubbingMuted: StateFlow<Boolean> = DubbingSessionRepository.isDubbingMuted
    val originalVolumeRatio: StateFlow<Float> = DubbingSessionRepository.originalVolumeRatio
    val isOriginalMuted: StateFlow<Boolean> = DubbingSessionRepository.isOriginalMuted
    val showDualSubtitles: StateFlow<Boolean> = DubbingSessionRepository.showDualSubtitles

    // Daily stats (H2 / H6 / H7)
    val dailyStats: StateFlow<DailyUsageStats> = DailyStatsRepository.stats

    // Persisted Preferences
    val targetLang: StateFlow<String> = repository.targetLangFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppConstants.DEFAULT_TARGET_LANG)

    val targetDialect: StateFlow<String> = repository.targetDialectFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val dubbingMode: StateFlow<String> = repository.dubbingModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferencesRepository.MODE_HYBRID)

    val voicePersona: StateFlow<String> = repository.voicePersonaFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppConstants.DEFAULT_VOICE_PERSONA)

    val accountTier: StateFlow<String> = repository.accountTierFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppConstants.TIER_FREE)

    val apiKey: StateFlow<String> = repository.apiKeyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val appLocale: StateFlow<String> = repository.appLocaleFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppConstants.LOCALE_SYSTEM)

    val voiceClarityEqEnabled: StateFlow<Boolean> = repository.voiceClarityEqEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val inputBgmFilterEnabled: StateFlow<Boolean> = repository.inputBgmFilterEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        viewModelScope.launch(exceptionHandler) {
            try {
                val snap = repository.readSnapshot()
                DubbingSessionRepository.setDubbingVolume(snap.volumeRatio)
                DubbingSessionRepository.setDubbingMuted(snap.isDubbingMuted)
                DubbingSessionRepository.setOriginalVolumeRatio(snap.originalVolume)
                DubbingSessionRepository.setOriginalMuted(snap.isOriginalMuted)
                DubbingSessionRepository.setShowDualSubtitles(snap.showDualSubtitles)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Error reading initial mixer settings", e)
            }
        }
        viewModelScope.launch(exceptionHandler) {
            try {
                repository.showDualSubtitlesFlow.collect { show ->
                    DubbingSessionRepository.setShowDualSubtitles(show)
                }
            } catch (e: Exception) {
                Log.e("MainViewModel", "Error observing showDualSubtitles", e)
            }
        }
    }

    /**
     * Atomic single-edit write clearing dialect when target language changes (fixes double-reconnect race).
     */
    fun updateTargetLang(lang: String) {
        viewModelScope.launch(exceptionHandler) {
            try {
                repository.updateTargetLangAndDialect(lang, "")
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to update target language", e)
            }
        }
    }

    fun updateTargetDialect(dialect: String) {
        viewModelScope.launch(exceptionHandler) {
            try {
                repository.updateTargetDialect(dialect)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to update target dialect", e)
            }
        }
    }

    fun setDubbingVolume(vol: Float) {
        DubbingSessionRepository.setDubbingVolume(vol)
        viewModelScope.launch(exceptionHandler) {
            try {
                repository.updateVolumeRatio(vol)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to save dubbing volume", e)
            }
        }
    }

    fun toggleDubbingMute() {
        DubbingSessionRepository.toggleDubbingMute()
        viewModelScope.launch(exceptionHandler) {
            try {
                repository.updateDubbingMuted(DubbingSessionRepository.isDubbingMuted.value)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to save dubbing mute", e)
            }
        }
    }

    fun setOriginalVolumeRatio(ratio: Float) {
        DubbingSessionRepository.setOriginalVolumeRatio(ratio)
        viewModelScope.launch(exceptionHandler) {
            try {
                repository.updateOriginalVolume(ratio)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to save original volume", e)
            }
        }
    }

    fun toggleOriginalMute() {
        // Keep STREAM_MUSIC >= 1 while actively capturing system audio (AOSP post-volume capture)
        if (DubbingSessionRepository.isCapturingState()) return
        DubbingSessionRepository.toggleOriginalMute()
        viewModelScope.launch(exceptionHandler) {
            try {
                repository.updateOriginalMuted(DubbingSessionRepository.isOriginalMuted.value)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to save original mute", e)
            }
        }
    }

    fun updateVoiceClarityEqEnabled(enabled: Boolean) {
        viewModelScope.launch(exceptionHandler) {
            try {
                repository.updateVoiceClarityEqEnabled(enabled)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to save voice clarity EQ", e)
            }
        }
    }

    fun updateInputBgmFilterEnabled(enabled: Boolean) {
        viewModelScope.launch(exceptionHandler) {
            try {
                repository.updateInputBgmFilterEnabled(enabled)
            } catch (e: Exception) {
                Log.e("MainViewModel", "Failed to save GTCRN input BGM filter", e)
            }
        }
    }

    fun clearError() {
        DubbingSessionRepository.clearError()
    }

    fun refreshDailyStats() {
        DailyStatsRepository.refreshCurrentDayAsync()
    }

    fun getLiveDailyStats(): DailyUsageStats {
        return DailyStatsRepository.getLiveSnapshot()
    }
}

class MainViewModelFactory(private val repository: UserPreferencesRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return MainViewModel(repository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

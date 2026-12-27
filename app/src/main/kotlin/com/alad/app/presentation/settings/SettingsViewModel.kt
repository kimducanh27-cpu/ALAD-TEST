package com.alad.app.presentation.settings

import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.alad.app.core.config.AppConstants
import com.alad.app.core.model.ErrorCategory
import com.alad.app.data.repository.DailyStatsRepository
import com.alad.app.data.repository.DubbingSessionRepository
import com.alad.app.data.repository.UserPreferencesRepository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val apiKey: String = "",
    val selectedModel: String = AppConstants.DEFAULT_GEMINI_LIVE_MODEL,
    val pendingModelSwitch: Boolean = false,
    val accountTier: String = AppConstants.TIER_FREE,
    val themeMode: String = AppConstants.THEME_DARK,
    val accentPalette: String = AppConstants.ACCENT_QUIET_INK,
    val iconStyle: String = AppConstants.ICON_STYLE_TONAL,
    val isDynamicColorSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    val appLocale: String = AppConstants.LOCALE_SYSTEM,
    val voicePersona: String = AppConstants.DEFAULT_VOICE_PERSONA,
    val showDualSubtitles: Boolean = true,
    val dubbingMode: String = UserPreferencesRepository.MODE_HYBRID,
    val bgDuckingMode: String = AppConstants.DEFAULT_BG_DUCKING_MODE,
    val voiceClarityEqEnabled: Boolean = true,
    val inputBgmFilterEnabled: Boolean = false,
    val liveCapsuleEnabled: Boolean = true,
    val canOpenPromotionSettings: Boolean = false
)

class SettingsViewModel(
    private val repository: UserPreferencesRepository,
    private val isDynamicColorSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
) : ViewModel() {
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e("SettingsViewModel", "Unhandled coroutine error", throwable)
    }

    val pendingModelSwitch: StateFlow<Boolean> = DubbingSessionRepository
        .pendingModelSwitchFlow(repository.selectedModelFlow)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val uiState: StateFlow<SettingsUiState> = combine(
        repository.snapshotFlow,
        pendingModelSwitch
    ) { snapshot, pending ->
        SettingsUiState(
            apiKey = snapshot.apiKey,
            selectedModel = snapshot.selectedModel,
            pendingModelSwitch = pending,
            accountTier = snapshot.accountTier,
            themeMode = snapshot.themeMode,
            accentPalette = AppConstants.resolveAccentPalette(snapshot.accentPalette, isDynamicColorSupported),
            iconStyle = snapshot.iconStyle,
            isDynamicColorSupported = isDynamicColorSupported,
            appLocale = snapshot.appLocale,
            voicePersona = snapshot.voicePersona,
            showDualSubtitles = snapshot.showDualSubtitles,
            dubbingMode = snapshot.dubbingMode,
            bgDuckingMode = snapshot.bgDuckingMode,
            voiceClarityEqEnabled = snapshot.voiceClarityEqEnabled,
            inputBgmFilterEnabled = snapshot.inputBgmFilterEnabled,
            liveCapsuleEnabled = snapshot.liveCapsuleEnabled
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = SettingsUiState(isDynamicColorSupported = isDynamicColorSupported)
    )

    val userApiKey: StateFlow<String> = repository.apiKeyFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val voicePersona: StateFlow<String> = repository.voicePersonaFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppConstants.DEFAULT_VOICE_PERSONA)

    val dubbingMode: StateFlow<String> = repository.dubbingModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferencesRepository.MODE_HYBRID)

    val showDualSubtitles: StateFlow<Boolean> = repository.showDualSubtitlesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val selectedModel: StateFlow<String> = repository.selectedModelFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppConstants.DEFAULT_GEMINI_LIVE_MODEL)

    val appLocale: StateFlow<String> = repository.appLocaleFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppConstants.LOCALE_SYSTEM)

    val themeMode: StateFlow<String> = repository.themeModeFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppConstants.THEME_DARK)

    val accentPalette: StateFlow<String> = repository.accentPaletteFlow
        .map { AppConstants.resolveAccentPalette(it, isDynamicColorSupported) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppConstants.ACCENT_QUIET_INK)

    val iconStyle: StateFlow<String> = repository.iconStyleFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppConstants.ICON_STYLE_TONAL)

    val liveCapsuleEnabled: StateFlow<Boolean> = repository.liveCapsuleEnabledFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val accountTier: StateFlow<String> = repository.accountTierFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppConstants.TIER_FREE)

    val targetLang: StateFlow<String> = repository.targetLangFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppConstants.DEFAULT_TARGET_LANG)

    val bgDuckingMode: StateFlow<String> = repository.bgDuckingModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppConstants.DEFAULT_BG_DUCKING_MODE)

    val voiceClarityEqEnabled: StateFlow<Boolean> = repository.voiceClarityEqEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val inputBgmFilterEnabled: StateFlow<Boolean> = repository.inputBgmFilterEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val lastErrorCategory: StateFlow<ErrorCategory> = DubbingSessionRepository.lastErrorCategory

    val lastQuotaHitEpochMs: StateFlow<Long?> = DailyStatsRepository.stats
        .map { it.lastQuotaHitEpochMs }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun updateApiKey(key: String) {
        DubbingSessionRepository.clearError()
        viewModelScope.launch(exceptionHandler) {
            repository.updateApiKey(key)
        }
    }

    fun updateVoicePersona(voice: String) {
        viewModelScope.launch(exceptionHandler) {
            repository.updateVoicePersona(voice)
        }
    }

    fun updateDubbingMode(mode: String) {
        viewModelScope.launch(exceptionHandler) {
            repository.updateDubbingMode(mode)
        }
    }

    fun updateShowDualSubtitles(show: Boolean) {
        DubbingSessionRepository.setShowDualSubtitles(show)
        viewModelScope.launch(exceptionHandler) {
            repository.updateShowDualSubtitles(show)
        }
    }

    fun updateSelectedModel(model: String) {
        viewModelScope.launch(exceptionHandler) {
            repository.updateSelectedModel(model)
        }
    }

    fun updateAppLocale(locale: String) {
        viewModelScope.launch(exceptionHandler) {
            repository.updateAppLocale(locale)
        }
    }

    fun updateThemeMode(themeMode: String) {
        viewModelScope.launch(exceptionHandler) {
            repository.updateThemeMode(themeMode)
        }
    }

    fun updateAccentPalette(accentPalette: String) {
        viewModelScope.launch(exceptionHandler) {
            repository.updateAccentPalette(accentPalette)
        }
    }

    fun updateIconStyle(iconStyle: String) {
        viewModelScope.launch(exceptionHandler) {
            repository.updateIconStyle(iconStyle)
        }
    }

    fun updateLiveCapsuleEnabled(enabled: Boolean) {
        viewModelScope.launch(exceptionHandler) {
            repository.updateLiveCapsuleEnabled(enabled)
        }
    }

    fun updateAccountTier(tier: String) {
        viewModelScope.launch(exceptionHandler) {
            repository.updateAccountTier(tier)
        }
    }

    fun updateBgDuckingMode(mode: String) {
        viewModelScope.launch(exceptionHandler) {
            repository.updateBgDuckingMode(mode)
        }
    }

    fun updateVoiceClarityEqEnabled(enabled: Boolean) {
        viewModelScope.launch(exceptionHandler) {
            repository.updateVoiceClarityEqEnabled(enabled)
        }
    }

    fun updateInputBgmFilterEnabled(enabled: Boolean) {
        viewModelScope.launch(exceptionHandler) {
            repository.updateInputBgmFilterEnabled(enabled)
        }
    }
}

class SettingsViewModelFactory(private val repository: UserPreferencesRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return SettingsViewModel(repository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

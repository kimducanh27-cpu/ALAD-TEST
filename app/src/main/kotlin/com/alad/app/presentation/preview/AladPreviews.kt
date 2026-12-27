package com.alad.app.presentation.preview

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.alad.app.core.config.AppConstants
import com.alad.app.core.model.ConnectionState
import com.alad.app.core.model.DailyUsageStats
import com.alad.app.core.model.ErrorCategory
import com.alad.app.core.service.FloatingCinemaSubtitlesContent
import com.alad.app.core.service.FloatingControllerCapsuleContent
import com.alad.app.core.subtitle.RollingSubtitleBuffer
import com.alad.app.data.repository.UserPreferencesRepository
import com.alad.app.presentation.main.MainScreenContent
import com.alad.app.presentation.main.MainUiState
import com.alad.app.presentation.main.PickerBottomSheetContent
import com.alad.app.presentation.main.PickerOption
import com.alad.app.presentation.main.TodaySummarySheetContent
import com.alad.app.presentation.settings.SettingsScreenContent
import com.alad.app.presentation.settings.SettingsUiState
import com.alad.app.ui.theme.ALADTheme

@Composable
private fun previewThemeMode(): String {
    val uiMode = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK
    return if (uiMode == Configuration.UI_MODE_NIGHT_YES) AppConstants.THEME_DARK else AppConstants.THEME_LIGHT
}

private fun sampleRolling(raw: String, maxGraphemes: Int): String {
    val buf = RollingSubtitleBuffer()
    buf.append(raw, 1_000L)
    return buf.getText(maxGraphemes)
}

@Preview(name = "main_idle_dark_393_en", widthDp = 393, heightDp = 852, locale = "en", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "main_idle_dark_360_vi", widthDp = 360, heightDp = 740, locale = "vi", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "main_idle_light_320_vi", widthDp = 320, heightDp = 568, locale = "vi", uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Preview(name = "main_idle_dark_320_vi_font2x", widthDp = 320, heightDp = 568, locale = "vi", fontScale = 2.0f, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "main_idle_dark_360_vi_font2x", widthDp = 360, heightDp = 740, locale = "vi", fontScale = 2.0f, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "main_idle_dark_360_en_font2x", widthDp = 360, heightDp = 740, locale = "en", fontScale = 2.0f, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun MainIdlePreview() {
    ALADTheme(themeMode = previewThemeMode()) {
        MainScreenContent(
            uiState = MainUiState(
                connectionState = ConnectionState.IDLE,
                lastErrorCategory = ErrorCategory.NONE,
                amplitude = 0f,
                liveSubtitleText = "",
                liveSourceSubtitleText = "",
                showDualSubtitles = true,
                selectedVoice = "Puck",
                selectedMode = UserPreferencesRepository.MODE_HYBRID,
                targetLang = "vi",
                targetDialect = "",
                dubbingVol = 0.85f,
                isDubbingMuted = false,
                originalVol = 0.30f,
                isOriginalMuted = false,
                isWidgetActive = false,
                canDrawOverlays = true
            ),
            snackbarHostState = remember { SnackbarHostState() },
            onOpenTodaySummary = {},
            onNavigateToSettings = {},
            onOpenLanguagePicker = {},
            onOpenDialectPicker = {},
            onOpenMixerSheet = {},
            onClearError = {},
            onDubbingVolChange = {},
            onToggleDubbingMute = {},
            onOriginalVolChange = {},
            onToggleOriginalMute = {},
            onStartStopClick = {},
            onToggleWidget = {},
            onRequestOverlayPermission = {}
        )
    }
}

@Preview(name = "main_live_dark_360_vi", widthDp = 360, heightDp = 740, locale = "vi", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "main_live_light_320_vi", widthDp = 320, heightDp = 568, locale = "vi", uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Preview(name = "main_live_dark_360_vi_font2x", widthDp = 360, heightDp = 740, locale = "vi", fontScale = 2.0f, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun MainLivePreview() {
    val stageVi = sampleRolling(
        "Phiên bản v1.3.0 giá $0.01 với tỷ lệ 3.5 giúp dịch trực tiếp rõ ràng hơn. Hệ thống giữ tối đa ba dòng phụ đề cuộn gọn gàng trên màn hình nhỏ.",
        RollingSubtitleBuffer.SUBTITLE_STAGE_GRAPHEMES
    )
    val stageSrc = sampleRolling(
        "Version v1.3.0 costs $0.01 at ratio 3.5 for clear live translation.",
        RollingSubtitleBuffer.SUBTITLE_STAGE_GRAPHEMES
    )
    ALADTheme(themeMode = previewThemeMode()) {
        MainScreenContent(
            uiState = MainUiState(
                connectionState = ConnectionState.READY,
                lastErrorCategory = ErrorCategory.NONE,
                amplitude = 0.62f,
                liveSubtitleText = stageVi,
                liveSourceSubtitleText = stageSrc,
                showDualSubtitles = true,
                selectedVoice = "Aoede",
                selectedMode = UserPreferencesRepository.MODE_HYBRID,
                targetLang = "vi",
                targetDialect = "",
                dubbingVol = 1.0f,
                isDubbingMuted = false,
                originalVol = 0.25f,
                isOriginalMuted = true,
                isWidgetActive = true,
                canDrawOverlays = false,
                isAiSpeakingDucking = true,
                captureSilenceWarning = false,
                isCapturing = false
            ),
            snackbarHostState = remember { SnackbarHostState() },
            onOpenTodaySummary = {},
            onNavigateToSettings = {},
            onOpenLanguagePicker = {},
            onOpenDialectPicker = {},
            onOpenMixerSheet = {},
            onClearError = {},
            onDubbingVolChange = {},
            onToggleDubbingMute = {},
            onOriginalVolChange = {},
            onToggleOriginalMute = {},
            onStartStopClick = {},
            onToggleWidget = {},
            onRequestOverlayPermission = {}
        )
    }
}

@Preview(name = "main_error_b2_dark_360_vi", widthDp = 360, heightDp = 740, locale = "vi", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "main_error_b2_light_320_en", widthDp = 320, heightDp = 568, locale = "en", uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Composable
fun MainErrorB2Preview() {
    ALADTheme(themeMode = previewThemeMode()) {
        MainScreenContent(
            uiState = MainUiState(
                connectionState = ConnectionState.ERROR,
                lastErrorCategory = ErrorCategory.QUOTA_429,
                amplitude = 0f,
                liveSubtitleText = "",
                liveSourceSubtitleText = "",
                showDualSubtitles = true,
                selectedVoice = "Puck",
                selectedMode = UserPreferencesRepository.MODE_HYBRID,
                targetLang = "vi",
                targetDialect = "",
                dubbingVol = 1.0f,
                isDubbingMuted = false,
                originalVol = 0.30f,
                isOriginalMuted = false,
                isWidgetActive = false,
                canDrawOverlays = true
            ),
            snackbarHostState = remember { SnackbarHostState() },
            onOpenTodaySummary = {},
            onNavigateToSettings = {},
            onOpenLanguagePicker = {},
            onOpenDialectPicker = {},
            onOpenMixerSheet = {},
            onClearError = {},
            onDubbingVolChange = {},
            onToggleDubbingMute = {},
            onOriginalVolChange = {},
            onToggleOriginalMute = {},
            onStartStopClick = {},
            onToggleWidget = {},
            onRequestOverlayPermission = {}
        )
    }
}

@Preview(name = "today_a1_429_dark_360_vi", widthDp = 360, heightDp = 640, locale = "vi", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "today_a1_429_light_320_vi_font2x", widthDp = 320, heightDp = 1120, locale = "vi", fontScale = 2.0f, uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Composable
fun TodaySummary429Preview() {
    ALADTheme(themeMode = previewThemeMode()) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            TodaySummarySheetContent(
                stats = DailyUsageStats(
                    usageDateKey = "2026-12-25",
                    todaySeconds = 75L,
                    todaySessions = 3,
                    todayPromptTokens = 100L,
                    todayResponseTokens = 100L,
                    todayApiUsageSeen = true,
                    lastQuotaHitEpochMs = 1_766_666_000_000L
                ),
                accountTier = AppConstants.TIER_FREE,
                apiKey = "",
                isVietnamese = true,
                onClose = {},
                onOpenExternalUrl = {}
            )
        }
    }
}

@Preview(name = "today_a1_paid_light_360_en", widthDp = 360, heightDp = 640, locale = "en", uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Preview(name = "today_a1_paid_dark_360_vi", widthDp = 360, heightDp = 640, locale = "vi", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun TodaySummaryPaidPreview() {
    val isVi = LocalConfiguration.current.locales.get(0)?.language == "vi"
    ALADTheme(themeMode = previewThemeMode()) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            TodaySummarySheetContent(
                stats = DailyUsageStats(
                    usageDateKey = "2026-12-25",
                    todaySeconds = 3_900L,
                    todaySessions = 2,
                    todayPromptTokens = 100L,
                    todayResponseTokens = 100L,
                    todayApiUsageSeen = true,
                    lastQuotaHitEpochMs = null
                ),
                accountTier = AppConstants.TIER_PAID,
                apiKey = "AQ.demo",
                isVietnamese = isVi,
                onClose = {},
                onOpenExternalUrl = {}
            )
        }
    }
}

@Preview(name = "settings_dark_360_vi", widthDp = 360, heightDp = 2250, locale = "vi", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "settings_light_360_en", widthDp = 360, heightDp = 2250, locale = "en", uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Preview(name = "settings_fenrir_light_320_en", widthDp = 320, heightDp = 2400, locale = "en", uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Preview(name = "settings_fenrir_dark_320_vi", widthDp = 320, heightDp = 2400, locale = "vi", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "settings_dark_320_vi_font2x", widthDp = 320, heightDp = 2950, locale = "vi", fontScale = 2.0f, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun SettingsScreenPreview() {
    val config = LocalConfiguration.current
    val isVi = config.locales.get(0)?.language == "vi"
    val mode = previewThemeMode()
    val voice = if (config.screenWidthDp <= 320 && config.fontScale < 1.5f) "Fenrir" else "Aoede"
    ALADTheme(themeMode = mode) {
        SettingsScreenContent(
            uiState = SettingsUiState(
                apiKey = "demo-key",
                selectedModel = AppConstants.MODEL_GEMINI_3_5_LIVE_TRANSLATE_PREVIEW,
                pendingModelSwitch = true,
                accountTier = AppConstants.TIER_PAID,
                themeMode = mode,
                appLocale = if (isVi) AppConstants.LOCALE_VI else AppConstants.LOCALE_EN,
                voicePersona = voice,
                showDualSubtitles = true,
                dubbingMode = UserPreferencesRepository.MODE_SUBTITLE_ONLY,
                bgDuckingMode = AppConstants.BG_DUCK_DYNAMIC_FOCUS,
                voiceClarityEqEnabled = true,
                inputBgmFilterEnabled = true
            ),
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onSelectThemeMode = {},
            onSelectAccentPalette = {},
            onSelectIconStyle = {},
            onSelectLocale = {},
            onApiKeyChange = {},
            onOpenGetApiKey = {},
            onSelectModel = {},
            onSelectTier = {},
            onSelectVoice = {},
            onToggleDualSubtitles = {},
            onSelectMode = {},
            onFeedbackClick = {},
            onReportBugClick = {}
        )
    }
}

@Preview(name = "picker_sheet_dark_360_vi", widthDp = 360, heightDp = 560, locale = "vi", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "picker_sheet_dark_320_vi_font2x", widthDp = 320, heightDp = 568, locale = "vi", fontScale = 2.0f, uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
fun PickerSheetPreview() {
    ALADTheme(themeMode = previewThemeMode()) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            PickerBottomSheetContent(
                title = "Giọng vùng miền / Phương ngữ",
                subtitle = "Chọn phương ngữ (Tùy chọn)",
                options = listOf(
                    PickerOption("", "Chuẩn / Mặc định"),
                    PickerOption("en-US", "American"),
                    PickerOption("en-GB", "British")
                ),
                selectedValue = "",
                searchable = true,
                searchPlaceholder = "Tìm kiếm",
                onSelect = {},
                onDismiss = {}
            )
        }
    }
}

@Preview(name = "overlay_dark_360_vi", widthDp = 360, heightDp = 320, locale = "vi", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Preview(name = "overlay_light_320_en", widthDp = 320, heightDp = 320, locale = "en", uiMode = Configuration.UI_MODE_NIGHT_NO, showBackground = true)
@Composable
fun OverlayPreview() {
    val overlaySub = sampleRolling(
        "Phiên bản v1.3.0 giá $0.01 giúp dịch trực tiếp gọn gàng trên cửa sổ nổi.",
        RollingSubtitleBuffer.SUBTITLE_OVERLAY_GRAPHEMES
    )
    ALADTheme(themeMode = previewThemeMode()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            FloatingControllerCapsuleContent(
                isRunning = true,
                isDubbingMuted = false,
                isSubtitleVisible = true,
                amplitude = 0.65f
            )
            FloatingCinemaSubtitlesContent(
                liveSubtitleText = overlaySub,
                liveSourceSubtitleText = "Version v1.3.0 keeps overlay crisp.",
                showDualSubtitles = true,
                isGeminiReady = true
            )
        }
    }
}
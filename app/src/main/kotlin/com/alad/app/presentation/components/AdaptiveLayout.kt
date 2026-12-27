package com.alad.app.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

object AladTestTags {
    const val TODAY_STATS_BTN = "today-stats-btn"
    const val SETTINGS_BTN = "settings-btn"
    const val STATUS_CARD = "status-card"
    const val STATUS_ERROR_BADGE = "status-error-badge"
    const val START_STOP_BTN = "start-stop-btn"
    const val WIDGET_SWITCH = "widget-switch"

    const val TODAY_SUMMARY_SHEET = "today-summary-sheet"
    const val TODAY_SUMMARY_CLOSE_BTN = "today-summary-sheet-close-btn"
    const val TODAY_DURATION_VALUE = "today-duration-value"
    const val TODAY_SESSIONS_VALUE = "today-sessions-value"
    const val TODAY_TOKENS_VALUE = "today-tokens-value"
    const val TODAY_COST_VALUE = "today-cost-value"
    const val TODAY_QUOTA_429_BADGE = "today-quota-429-badge"
    const val TODAY_AISTUDIO_LINK = "today-aistudio-link"
    const val TODAY_PRICING_DATE = "today-pricing-date"

    const val SETTINGS_THEME_TOGGLE = "settings-theme-toggle"
    const val SETTINGS_THEME_DARK = "settings-theme-dark"
    const val SETTINGS_THEME_LIGHT = "settings-theme-light"
    const val SETTINGS_THEME_SYSTEM = "settings-theme-system"
    const val SETTINGS_ACCENT_PREFIX = "settings-accent-"
    const val SETTINGS_ICON_STYLE_PREFIX = "settings-icon-style-"
    const val SETTINGS_LOCALE_EN = "settings-locale-option-en"
    const val SETTINGS_LOCALE_VI = "settings-locale-option-vi"
    const val SETTINGS_MODEL_4 = "settings-model-option-gemini-4-live-translate"
    const val SETTINGS_MODEL_3_5 = "settings-model-option-gemini-3.5-live-translate-preview"
    const val SETTINGS_MODEL_PENDING_BADGE = "settings-model-pending-badge"
    const val SETTINGS_TIER_FREE = "settings-tier-option-free"
    const val SETTINGS_TIER_PAID = "settings-tier-option-paid"
    const val SETTINGS_FEEDBACK_BTN = "settings-feedback-btn"
    const val SETTINGS_REPORT_BTN = "settings-report-btn"

    // S2S G2 tags
    const val BG_AUDIO_CARD = "bg-audio-card"
    const val BG_DUCKING_OPTION_DYNAMIC = "bg-ducking-option-dynamic_focus"
    const val BG_DUCKING_OPTION_STATIC = "bg-ducking-option-static_mixer"
    const val VOICE_CLARITY_EQ_SWITCH = "voice-clarity-eq-switch"
    const val INPUT_BGM_FILTER_SWITCH = "input-bgm-filter-switch"

    const val AI_DUCKING_INDICATOR = "ai-ducking-indicator"
    const val CAPTURE_SILENCE_WARNING_BANNER = "capture-silence-warning-banner"
}

@Composable
fun AdaptivePair(
    stack: Boolean,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    if (stack) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            first(Modifier.fillMaxWidth())
            second(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            first(Modifier.weight(1f).fillMaxHeight())
            second(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

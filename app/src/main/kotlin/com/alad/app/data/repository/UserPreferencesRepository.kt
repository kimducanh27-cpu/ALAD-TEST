package com.alad.app.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.alad.app.core.config.AppConstants
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "alad_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

data class UserPreferencesSnapshot(
    val apiKey: String,
    val selectedModel: String,
    val targetLang: String,
    val targetDialect: String,
    val volumeRatio: Float,
    val isDubbingMuted: Boolean,
    val originalVolume: Float,
    val isOriginalMuted: Boolean,
    val voicePersona: String,
    val dubbingMode: String,
    val showDualSubtitles: Boolean,
    val appLocale: String,
    val themeMode: String,
    val accountTier: String,
    val bgDuckingMode: String = AppConstants.DEFAULT_BG_DUCKING_MODE,
    val voiceClarityEqEnabled: Boolean = true,
    val inputBgmFilterEnabled: Boolean = false,
    val accentPalette: String = AppConstants.ACCENT_QUIET_INK,
    val iconStyle: String = AppConstants.ICON_STYLE_TONAL,
    val overlayDockSide: String = AppConstants.DEFAULT_OVERLAY_DOCK_SIDE,
    val overlayDockYFraction: Float = AppConstants.DEFAULT_OVERLAY_DOCK_Y_FRACTION,
    val liveCapsuleEnabled: Boolean = true
)

class UserPreferencesRepository internal constructor(
    private val store: DataStore<Preferences>
) {
    constructor(context: Context) : this(context.dataStore)

    companion object {
        // Legacy keys kept for safe fallback / non-breaking schema
        val WS_URL = stringPreferencesKey("ws_url")
        val SOURCE_LANG = stringPreferencesKey("source_lang")

        // Active settings keys
        val API_KEY = stringPreferencesKey("api_key")
        val TARGET_LANG = stringPreferencesKey("target_lang")
        val TARGET_DIALECT = stringPreferencesKey("target_dialect")
        val VOLUME_RATIO = floatPreferencesKey("volume_ratio")
        val IS_DUBBING_MUTED = booleanPreferencesKey("is_dubbing_muted")
        val ORIGINAL_VOLUME = floatPreferencesKey("original_volume")
        val IS_ORIGINAL_MUTED = booleanPreferencesKey("is_original_muted")
        val VOICE_PERSONA = stringPreferencesKey("voice_persona")
        val DUBBING_MODE = stringPreferencesKey("dubbing_mode")
        val SHOW_DUAL_SUBTITLES = booleanPreferencesKey("show_dual_subtitles")

        // Waves 1-2 B1.1 / B2 keys
        val SELECTED_MODEL = stringPreferencesKey("selected_model")
        val APP_LOCALE = stringPreferencesKey("app_locale")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_PALETTE = stringPreferencesKey("accent_palette")
        val ICON_STYLE = stringPreferencesKey("icon_style")
        val OVERLAY_DOCK_SIDE = stringPreferencesKey("overlay_dock_side")
        val OVERLAY_DOCK_Y_FRACTION = floatPreferencesKey("overlay_dock_y_fraction")
        val LIVE_CAPSULE_ENABLED = booleanPreferencesKey("live_capsule_enabled")
        val ACCOUNT_TIER = stringPreferencesKey("account_tier")

        // S2S G2 keys (legacy TTS keys on disk are safely ignored by DataStore Preferences)
        val BG_DUCKING_MODE = stringPreferencesKey("bg_ducking_mode")
        val VOICE_CLARITY_EQ_ENABLED = booleanPreferencesKey("voice_clarity_eq_enabled")
        val INPUT_BGM_FILTER_ENABLED = booleanPreferencesKey("input_bgm_filter_enabled")

        const val MODE_HYBRID = "HYBRID"
        const val MODE_AUDIO_ONLY = "AUDIO_ONLY"
        const val MODE_SUBTITLE_ONLY = "SUBTITLE_ONLY"

        val AVAILABLE_VOICES = listOf(
            "Puck",
            "Charon",
            "Aoede",
            "Fenrir",
            "Kore"
        )

        val VALID_MODES = setOf(MODE_HYBRID, MODE_AUDIO_ONLY, MODE_SUBTITLE_ONLY)
    }

    private val safeData: Flow<Preferences> = store.data.catch { exception ->
        if (exception is IOException) {
            emit(emptyPreferences())
        } else {
            throw exception
        }
    }

    private fun toSnapshot(prefs: Preferences): UserPreferencesSnapshot {
        val rawVoice = prefs[VOICE_PERSONA]
        val voice = if (rawVoice != null && rawVoice in AVAILABLE_VOICES) rawVoice else AppConstants.DEFAULT_VOICE_PERSONA
        val rawMode = prefs[DUBBING_MODE]
        val mode = if (rawMode != null && rawMode in VALID_MODES) rawMode else MODE_HYBRID
        return UserPreferencesSnapshot(
            apiKey = prefs[API_KEY] ?: "",
            selectedModel = AppConstants.resolveGeminiLiveModel(prefs[SELECTED_MODEL]),
            targetLang = AppConstants.resolveTargetLang(prefs[TARGET_LANG]),
            targetDialect = prefs[TARGET_DIALECT] ?: "",
            volumeRatio = (prefs[VOLUME_RATIO] ?: 1.0f).coerceIn(0f, 1f),
            isDubbingMuted = prefs[IS_DUBBING_MUTED] ?: false,
            originalVolume = (prefs[ORIGINAL_VOLUME] ?: 0.30f).coerceIn(0f, 1f),
            isOriginalMuted = prefs[IS_ORIGINAL_MUTED] ?: false,
            voicePersona = voice,
            dubbingMode = mode,
            showDualSubtitles = prefs[SHOW_DUAL_SUBTITLES] ?: true,
            appLocale = AppConstants.resolveAppLocale(prefs[APP_LOCALE]),
            themeMode = AppConstants.resolveThemeMode(prefs[THEME_MODE]),
            accountTier = AppConstants.resolveAccountTier(prefs[ACCOUNT_TIER]),
            bgDuckingMode = AppConstants.resolveBgDuckingMode(prefs[BG_DUCKING_MODE]),
            voiceClarityEqEnabled = prefs[VOICE_CLARITY_EQ_ENABLED] ?: true,
            inputBgmFilterEnabled = prefs[INPUT_BGM_FILTER_ENABLED] ?: false,
            accentPalette = AppConstants.resolveAccentPalette(prefs[ACCENT_PALETTE], isDynamicSupported = true),
            iconStyle = AppConstants.resolveIconStyle(prefs[ICON_STYLE]),
            overlayDockSide = AppConstants.resolveOverlayDockSide(prefs[OVERLAY_DOCK_SIDE]),
            overlayDockYFraction = AppConstants.resolveOverlayDockYFraction(prefs[OVERLAY_DOCK_Y_FRACTION]),
            liveCapsuleEnabled = prefs[LIVE_CAPSULE_ENABLED] ?: true
        )
    }

    val snapshotFlow: Flow<UserPreferencesSnapshot> = safeData.map(::toSnapshot).distinctUntilChanged()

    suspend fun readSnapshot(): UserPreferencesSnapshot = snapshotFlow.first()

    /**
     * Single atomic emission of (targetLang, targetDialect) from one DataStore snapshot.
     * Prevents torn (newLang, oldDialect) intermediate tuples that combine() can produce.
     */
    val targetLangAndDialectFlow: Flow<Pair<String, String>> = safeData
        .map { prefs ->
            AppConstants.resolveTargetLang(prefs[TARGET_LANG]) to (prefs[TARGET_DIALECT] ?: "")
        }
        .distinctUntilChanged()

    val apiKeyFlow: Flow<String> = safeData.map { it[API_KEY] ?: "" }.distinctUntilChanged()

    val targetLangFlow: Flow<String> = safeData
        .map { AppConstants.resolveTargetLang(it[TARGET_LANG]) }
        .distinctUntilChanged()

    val targetDialectFlow: Flow<String> = safeData
        .map { it[TARGET_DIALECT] ?: "" }
        .distinctUntilChanged()

    val volumeRatioFlow: Flow<Float> = safeData
        .map { (it[VOLUME_RATIO] ?: 1.0f).coerceIn(0f, 1f) }
        .distinctUntilChanged()

    val isDubbingMutedFlow: Flow<Boolean> = safeData
        .map { it[IS_DUBBING_MUTED] ?: false }
        .distinctUntilChanged()

    val originalVolumeFlow: Flow<Float> = safeData
        .map { (it[ORIGINAL_VOLUME] ?: 0.30f).coerceIn(0f, 1f) }
        .distinctUntilChanged()

    val isOriginalMutedFlow: Flow<Boolean> = safeData
        .map { it[IS_ORIGINAL_MUTED] ?: false }
        .distinctUntilChanged()

    val voicePersonaFlow: Flow<String> = safeData
        .map { raw ->
            val v = raw[VOICE_PERSONA]
            if (v != null && v in AVAILABLE_VOICES) v else AppConstants.DEFAULT_VOICE_PERSONA
        }
        .distinctUntilChanged()

    val dubbingModeFlow: Flow<String> = safeData
        .map { raw ->
            val m = raw[DUBBING_MODE]
            if (m != null && m in VALID_MODES) m else MODE_HYBRID
        }
        .distinctUntilChanged()

    val showDualSubtitlesFlow: Flow<Boolean> = safeData
        .map { it[SHOW_DUAL_SUBTITLES] ?: true }
        .distinctUntilChanged()

    val selectedModelFlow: Flow<String> = safeData
        .map { AppConstants.resolveGeminiLiveModel(it[SELECTED_MODEL]) }
        .distinctUntilChanged()

    val appLocaleFlow: Flow<String> = safeData
        .map { AppConstants.resolveAppLocale(it[APP_LOCALE]) }
        .distinctUntilChanged()

    val themeModeFlow: Flow<String> = safeData
        .map { AppConstants.resolveThemeMode(it[THEME_MODE]) }
        .distinctUntilChanged()

    val accentPaletteFlow: Flow<String> = safeData
        .map { AppConstants.resolveAccentPalette(it[ACCENT_PALETTE], isDynamicSupported = true) }
        .distinctUntilChanged()

    val iconStyleFlow: Flow<String> = safeData
        .map { AppConstants.resolveIconStyle(it[ICON_STYLE]) }
        .distinctUntilChanged()

    val liveCapsuleEnabledFlow: Flow<Boolean> = safeData
        .map { it[LIVE_CAPSULE_ENABLED] ?: true }
        .distinctUntilChanged()

    val accountTierFlow: Flow<String> = safeData
        .map { AppConstants.resolveAccountTier(it[ACCOUNT_TIER]) }
        .distinctUntilChanged()

    val bgDuckingModeFlow: Flow<String> = safeData
        .map { AppConstants.resolveBgDuckingMode(it[BG_DUCKING_MODE]) }
        .distinctUntilChanged()

    val voiceClarityEqEnabledFlow: Flow<Boolean> = safeData
        .map { it[VOICE_CLARITY_EQ_ENABLED] ?: true }
        .distinctUntilChanged()

    val inputBgmFilterEnabledFlow: Flow<Boolean> = safeData
        .map { it[INPUT_BGM_FILTER_ENABLED] ?: false }
        .distinctUntilChanged()

    suspend fun updateApiKey(key: String) {
        store.edit { it[API_KEY] = key }
    }

    /**
     * Atomic language + dialect update to prevent two-write double WebSocket reconnects.
     */
    suspend fun updateTargetLangAndDialect(lang: String, dialect: String = "") {
        val resolvedLang = AppConstants.resolveTargetLang(lang)
        store.edit { prefs ->
            prefs[TARGET_LANG] = resolvedLang
            prefs[TARGET_DIALECT] = dialect
        }
    }

    suspend fun updateTargetDialect(dialect: String) {
        store.edit { it[TARGET_DIALECT] = dialect }
    }

    suspend fun updateVolumeRatio(ratio: Float) {
        store.edit { it[VOLUME_RATIO] = ratio.coerceIn(0f, 1f) }
    }

    suspend fun updateDubbingMuted(muted: Boolean) {
        store.edit { it[IS_DUBBING_MUTED] = muted }
    }

    suspend fun updateOriginalVolume(volume: Float) {
        store.edit { it[ORIGINAL_VOLUME] = volume.coerceIn(0f, 1f) }
    }

    suspend fun updateOriginalMuted(muted: Boolean) {
        store.edit { it[IS_ORIGINAL_MUTED] = muted }
    }

    suspend fun updateVoicePersona(voice: String) {
        val valid = if (voice in AVAILABLE_VOICES) voice else AppConstants.DEFAULT_VOICE_PERSONA
        store.edit { it[VOICE_PERSONA] = valid }
    }

    suspend fun updateDubbingMode(mode: String) {
        val valid = if (mode in VALID_MODES) mode else MODE_HYBRID
        store.edit { it[DUBBING_MODE] = valid }
    }

    suspend fun updateShowDualSubtitles(show: Boolean) {
        store.edit { it[SHOW_DUAL_SUBTITLES] = show }
    }

    suspend fun updateSelectedModel(model: String) {
        val resolved = AppConstants.resolveGeminiLiveModel(model)
        store.edit { it[SELECTED_MODEL] = resolved }
    }

    suspend fun updateAppLocale(locale: String) {
        val resolved = AppConstants.resolveAppLocale(locale)
        store.edit { it[APP_LOCALE] = resolved }
    }

    suspend fun updateThemeMode(themeMode: String) {
        val resolved = AppConstants.resolveThemeMode(themeMode)
        store.edit { it[THEME_MODE] = resolved }
    }

    suspend fun updateAccentPalette(accentPalette: String) {
        val resolved = AppConstants.resolveAccentPalette(accentPalette, isDynamicSupported = true)
        store.edit { it[ACCENT_PALETTE] = resolved }
    }

    suspend fun updateIconStyle(iconStyle: String) {
        val resolved = AppConstants.resolveIconStyle(iconStyle)
        store.edit { it[ICON_STYLE] = resolved }
    }

    /**
     * Single atomic write for Floating Pet dock position on drag end or TalkBack side toggle.
     */
    suspend fun updateOverlayDock(side: String, yFraction: Float) {
        val resolvedSide = AppConstants.resolveOverlayDockSide(side)
        val resolvedFraction = AppConstants.resolveOverlayDockYFraction(yFraction)
        store.edit { prefs ->
            prefs[OVERLAY_DOCK_SIDE] = resolvedSide
            prefs[OVERLAY_DOCK_Y_FRACTION] = resolvedFraction
        }
    }

    suspend fun updateLiveCapsuleEnabled(enabled: Boolean) {
        store.edit { it[LIVE_CAPSULE_ENABLED] = enabled }
    }

    suspend fun updateAccountTier(tier: String) {
        val resolved = AppConstants.resolveAccountTier(tier)
        store.edit { it[ACCOUNT_TIER] = resolved }
    }

    suspend fun updateBgDuckingMode(mode: String) {
        val resolved = AppConstants.resolveBgDuckingMode(mode)
        store.edit { it[BG_DUCKING_MODE] = resolved }
    }

    suspend fun updateVoiceClarityEqEnabled(enabled: Boolean) {
        store.edit { it[VOICE_CLARITY_EQ_ENABLED] = enabled }
    }

    suspend fun updateInputBgmFilterEnabled(enabled: Boolean) {
        store.edit { it[INPUT_BGM_FILTER_ENABLED] = enabled }
    }
}

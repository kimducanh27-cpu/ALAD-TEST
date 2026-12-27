package com.alad.app.core.config

import java.net.URLEncoder

object AppConstants {
    const val APP_VERSION = "1.3.0"
    const val SUPPORT_EMAIL = "alad.mobile.support@gmail.com"
    const val PRICING_EFFECTIVE_DATE = "2026-12-25"
    const val AI_STUDIO_APIKEY_URL = "https://aistudio.google.com/app/apikey"
    const val CLOUD_BILLING_URL = "https://console.cloud.google.com/billing"

    const val EXTRA_INITIAL_SCREEN = "EXTRA_INITIAL_SCREEN"
    const val SCREEN_MAIN = "MAIN"
    const val SCREEN_SETTINGS = "SETTINGS"

    const val MODEL_GEMINI_4_LIVE_TRANSLATE = "gemini-4-live-translate"
    const val MODEL_GEMINI_3_5_LIVE_TRANSLATE_PREVIEW = "gemini-3.5-live-translate-preview"
    const val DEFAULT_GEMINI_LIVE_MODEL = MODEL_GEMINI_4_LIVE_TRANSLATE

    val GEMINI_LIVE_MODELS: List<String> = listOf(
        MODEL_GEMINI_4_LIVE_TRANSLATE,
        MODEL_GEMINI_3_5_LIVE_TRANSLATE_PREVIEW
    )

    const val BG_DUCK_DYNAMIC_FOCUS = "dynamic_focus"
    const val BG_DUCK_STATIC_MIXER = "static_mixer"
    const val DEFAULT_BG_DUCKING_MODE = BG_DUCK_DYNAMIC_FOCUS
    val BG_DUCKING_MODES: List<String> = listOf(BG_DUCK_DYNAMIC_FOCUS, BG_DUCK_STATIC_MIXER)

    const val GTCRN_MODEL_ASSET_NAME = "gtcrn_simple.onnx"

    const val LOCALE_SYSTEM = "system"
    const val LOCALE_EN = "en"
    const val LOCALE_VI = "vi"

    const val THEME_DARK = "dark"
    const val THEME_LIGHT = "light"
    const val THEME_SYSTEM = "system"

    const val ACCENT_QUIET_INK = "quiet_ink"
    const val ACCENT_TEAL = "teal"
    const val ACCENT_COBALT = "cobalt"
    const val ACCENT_AMBER = "amber"
    const val ACCENT_PLUM = "plum"
    const val ACCENT_DYNAMIC = "dynamic"

    const val ICON_STYLE_TONAL = "tonal"
    const val ICON_STYLE_OUTLINED = "outlined"
    const val ICON_STYLE_MINIMAL = "minimal"

    const val OVERLAY_DOCK_LEFT = "left"
    const val OVERLAY_DOCK_RIGHT = "right"
    const val DEFAULT_OVERLAY_DOCK_SIDE = OVERLAY_DOCK_RIGHT
    const val DEFAULT_OVERLAY_DOCK_Y_FRACTION = 0.62f

    // Magic Capsule / Android 16 Live Updates & HyperOS Focus constants
    const val CHANNEL_ID_DUBBING = "alad_dubbing_channel"
    const val CHANNEL_ID_LIVE_CAPSULE = "alad_live_capsule"
    const val LIVE_CAPSULE_MIN_GAP_MS = 600L
    const val HYPEROS_PARAM_MAX_BYTES = 3072
    const val LIVE_CAPSULE_ISLAND_CHARS = 6
    const val HYPEROS_FOCUS_CHECK_TTL_MS = 60_000L
    const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    const val ACTION_PROMOTION_SETTINGS = "android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS"
    const val EXTRA_MIUI_FOCUS_PARAM = "miui.focus.param"
    const val EXTRA_MIUI_FOCUS_PICS = "miui.focus.pics"
    const val EXTRA_MIUI_FOCUS_ACTIONS = "miui.focus.actions"
    const val EXTRA_MIUI_FOCUS_PIC_ICON = "miui.focus.pic_icon"
    const val EXTRA_MIUI_FOCUS_ACTION_0 = "miui.focus.action_0"
    const val EXTRA_MIUI_FOCUS_ACTION_1 = "miui.focus.action_1"

    const val TIER_FREE = "free"
    const val TIER_PAID = "paid"

    const val DEFAULT_TARGET_LANG = "fa"
    const val DEFAULT_VOICE_PERSONA = "Puck"

    const val SETUP_TIMEOUT_MS = 8_000L
    const val CHECKPOINT_INTERVAL_MS = 60_000L

    private val API_KEY_REGEX = Regex("^[\\x21-\\x7E]+$")

    private val ALLOWLISTED_REGIONAL_BCP47 = mapOf(
        "zh-hans" to "zh-Hans",
        "zh-hant" to "zh-Hant",
        "pt-br" to "pt-BR",
        "pt-pt" to "pt-PT"
    )

    private val BCP47_BASE_REMAP = mapOf(
        "iw" to "he",
        "jw" to "jv",
        "in" to "id",
        "ji" to "yi",
        "zh" to "zh-Hans",
        "pt" to "pt-BR"
    )

    fun isValidApiKey(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.isNotEmpty() && API_KEY_REGEX.matches(trimmed)
    }

    fun isVertexExpressKey(raw: String?): Boolean {
        return raw?.trim()?.startsWith("AQ.") == true
    }

    fun resolveGeminiLiveModel(raw: String?): String {
        val trimmed = raw?.trim()
        return if (trimmed != null && trimmed in GEMINI_LIVE_MODELS) {
            trimmed
        } else {
            DEFAULT_GEMINI_LIVE_MODEL
        }
    }

    fun resolveBgDuckingMode(raw: String?): String {
        return when (raw?.trim()?.lowercase()) {
            BG_DUCK_STATIC_MIXER -> BG_DUCK_STATIC_MIXER
            else -> BG_DUCK_DYNAMIC_FOCUS
        }
    }

    fun resolveAppLocale(raw: String?): String {
        return when (raw?.trim()?.lowercase()) {
            LOCALE_EN -> LOCALE_EN
            LOCALE_VI -> LOCALE_VI
            LOCALE_SYSTEM -> LOCALE_SYSTEM
            else -> LOCALE_SYSTEM
        }
    }

    fun resolveEffectiveLocaleTag(appLocale: String, systemLanguageTag: String): String {
        return when (resolveAppLocale(appLocale)) {
            LOCALE_VI -> LOCALE_VI
            LOCALE_EN -> LOCALE_EN
            else -> if (systemLanguageTag.lowercase().startsWith("vi")) LOCALE_VI else LOCALE_EN
        }
    }

    fun resolveThemeMode(raw: String?): String {
        return when (raw?.trim()?.lowercase()) {
            THEME_LIGHT -> THEME_LIGHT
            THEME_SYSTEM -> THEME_SYSTEM
            else -> THEME_DARK
        }
    }

    fun resolveAccentPalette(raw: String?, isDynamicSupported: Boolean = true): String {
        return when (raw?.trim()?.lowercase()) {
            ACCENT_QUIET_INK -> ACCENT_QUIET_INK
            ACCENT_TEAL -> ACCENT_TEAL
            ACCENT_COBALT -> ACCENT_COBALT
            ACCENT_AMBER -> ACCENT_AMBER
            ACCENT_PLUM -> ACCENT_PLUM
            ACCENT_DYNAMIC -> if (isDynamicSupported) ACCENT_DYNAMIC else ACCENT_QUIET_INK
            else -> ACCENT_QUIET_INK
        }
    }

    fun resolveIconStyle(raw: String?): String {
        return when (raw?.trim()?.lowercase()) {
            ICON_STYLE_OUTLINED -> ICON_STYLE_OUTLINED
            ICON_STYLE_MINIMAL -> ICON_STYLE_MINIMAL
            else -> ICON_STYLE_TONAL
        }
    }

    fun resolveOverlayDockSide(raw: String?): String {
        return when (raw?.trim()?.lowercase()) {
            OVERLAY_DOCK_LEFT -> OVERLAY_DOCK_LEFT
            else -> OVERLAY_DOCK_RIGHT
        }
    }

    fun resolveOverlayDockYFraction(raw: Float?): Float {
        if (raw == null || !raw.isFinite()) return DEFAULT_OVERLAY_DOCK_Y_FRACTION
        return raw.coerceIn(0f, 1f)
    }

    fun resolveAccountTier(raw: String?): String {
        return if (raw?.trim()?.lowercase() == TIER_PAID) TIER_PAID else TIER_FREE
    }

    fun resolveTargetLang(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed.isNotEmpty()) trimmed else DEFAULT_TARGET_LANG
    }

    fun normalizeBcp47(rawCode: String): String {
        val trimmed = rawCode.trim()
        if (trimmed.isEmpty()) return "en"
        val lower = trimmed.lowercase()
        ALLOWLISTED_REGIONAL_BCP47[lower]?.let { return it }
        val base = lower.substringBefore('-')
        BCP47_BASE_REMAP[base]?.let { return it }
        return base
    }

    fun encodeRfc3986(text: String): String {
        return URLEncoder.encode(text, "UTF-8")
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~")
    }
}

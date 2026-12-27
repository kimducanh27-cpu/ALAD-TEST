package com.alad.app.core.locale

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.alad.app.core.config.AppConstants
import java.util.Locale

object LocaleHelper {
    /**
     * Applies per-app locale via AppCompatDelegate (API 33+ platform LocaleManager,
     * API 29-32 AppLocalesMetadataHolderService autoStoreLocales).
     */
    fun applyAppLocale(appLocale: String) {
        val locales = when (AppConstants.resolveAppLocale(appLocale)) {
            AppConstants.LOCALE_EN -> LocaleListCompat.forLanguageTags("en")
            AppConstants.LOCALE_VI -> LocaleListCompat.forLanguageTags("vi")
            else -> LocaleListCompat.getEmptyLocaleList()
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }

    /**
     * Reads any explicit per-app locale set via AppCompatDelegate / Android 13+ System Settings.
     * Returns "en" or "vi" if an explicit override is active, or null when following system default.
     */
    fun readPlatformOverrideLocale(): String? {
        val appLocales = runCatching { AppCompatDelegate.getApplicationLocales() }.getOrNull()
        if (appLocales == null || appLocales.isEmpty) return null
        val tag = appLocales.get(0)?.toLanguageTag()?.lowercase().orEmpty()
        return when {
            tag.startsWith("vi") -> AppConstants.LOCALE_VI
            tag.startsWith("en") -> AppConstants.LOCALE_EN
            else -> null
        }
    }

    /**
     * Reconciles Android 13+ per-app System Language Settings with persisted DataStore app_locale.
     */
    fun resolveReconciledAppLocale(storedAppLocale: String): String {
        val platformOverride = readPlatformOverrideLocale()
        val resolvedStored = AppConstants.resolveAppLocale(storedAppLocale)
        return platformOverride ?: resolvedStored
    }

    /**
     * Resolves effective UI language tag ("en" or "vi") from persisted app_locale,
     * platform per-app locale override (API 33+), and current Context.
     */
    fun effectiveLocaleTag(context: Context, appLocale: String): String {
        val reconciled = resolveReconciledAppLocale(appLocale)
        val currentLocales = context.resources.configuration.locales
        val systemTag = if (!currentLocales.isEmpty) currentLocales.get(0).toLanguageTag() else Locale.getDefault().toLanguageTag()
        return AppConstants.resolveEffectiveLocaleTag(reconciled, systemTag)
    }

    /**
     * Pure bitmask helper clearing UI_MODE_NIGHT_MASK bits before applying a new mask.
     */
    fun applyNightModeMask(currentUiMode: Int, nightModeMask: Int): Int {
        val sanitized = nightModeMask and Configuration.UI_MODE_NIGHT_MASK
        if (sanitized == Configuration.UI_MODE_NIGHT_UNDEFINED) return currentUiMode
        return (currentUiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or sanitized
    }

    /**
     * Creates a localized Configuration Context for active Services & Overlay views so
     * language and night-mode changes apply immediately in place without restarting Service or WebSocket.
     */
    fun localizedContext(
        base: Context,
        appLocale: String,
        nightModeMask: Int? = null
    ): Context {
        val tag = effectiveLocaleTag(base, appLocale)
        val targetLocale = Locale.forLanguageTag(tag)
        val config = Configuration(base.resources.configuration)
        config.setLocale(targetLocale)
        config.setLayoutDirection(targetLocale)
        if (nightModeMask != null) {
            config.uiMode = applyNightModeMask(config.uiMode, nightModeMask)
        }
        return base.createConfigurationContext(config)
    }

    fun isVietnamese(context: Context, appLocale: String): Boolean {
        return effectiveLocaleTag(context, appLocale) == AppConstants.LOCALE_VI
    }
}

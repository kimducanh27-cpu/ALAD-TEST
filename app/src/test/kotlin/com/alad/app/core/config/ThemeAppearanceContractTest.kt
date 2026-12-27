package com.alad.app.core.config

import android.content.res.Configuration
import androidx.compose.ui.graphics.Color
import com.alad.app.core.locale.LocaleHelper
import com.alad.app.ui.theme.EqDarkDangerStopCta
import com.alad.app.ui.theme.EqDarkLiveEmerald
import com.alad.app.ui.theme.EqLightDangerStopCta
import com.alad.app.ui.theme.EqLightLiveEmerald
import com.alad.app.ui.theme.aladColorSchemeFor
import com.alad.app.ui.theme.aladEditorialColorsFor
import com.alad.app.ui.theme.resolveIsDarkTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeAppearanceContractTest {

    @Test
    fun resolveThemeModeHandlesAllValidAndFallbackCases() {
        assertEquals(AppConstants.THEME_DARK, AppConstants.resolveThemeMode("dark"))
        assertEquals(AppConstants.THEME_LIGHT, AppConstants.resolveThemeMode("light"))
        assertEquals(AppConstants.THEME_SYSTEM, AppConstants.resolveThemeMode("system"))
        assertEquals(AppConstants.THEME_SYSTEM, AppConstants.resolveThemeMode("  SYSTEM "))
        assertEquals(AppConstants.THEME_DARK, AppConstants.resolveThemeMode(null))
        assertEquals(AppConstants.THEME_DARK, AppConstants.resolveThemeMode(""))
        assertEquals(AppConstants.THEME_DARK, AppConstants.resolveThemeMode("unknown"))
    }

    @Test
    fun resolveIsDarkThemeUsesExplicitThreeBranchSystemMapping() {
        assertTrue(resolveIsDarkTheme(AppConstants.THEME_DARK, systemIsDark = false))
        assertTrue(resolveIsDarkTheme(AppConstants.THEME_DARK, systemIsDark = true))
        assertFalse(resolveIsDarkTheme(AppConstants.THEME_LIGHT, systemIsDark = true))
        assertFalse(resolveIsDarkTheme(AppConstants.THEME_LIGHT, systemIsDark = false))
        assertTrue(resolveIsDarkTheme(AppConstants.THEME_SYSTEM, systemIsDark = true))
        assertFalse(resolveIsDarkTheme(AppConstants.THEME_SYSTEM, systemIsDark = false))
    }

    @Test
    fun resolveAccentPaletteEnforcesCuratedDynamicAndEmeraldFallback() {
        val curated = listOf(
            AppConstants.ACCENT_QUIET_INK,
            AppConstants.ACCENT_TEAL,
            AppConstants.ACCENT_COBALT,
            AppConstants.ACCENT_AMBER,
            AppConstants.ACCENT_PLUM
        )
        curated.forEach { palette ->
            assertEquals(palette, AppConstants.resolveAccentPalette(palette, isDynamicSupported = true))
            assertEquals(palette, AppConstants.resolveAccentPalette(palette, isDynamicSupported = false))
        }
        assertEquals(AppConstants.ACCENT_DYNAMIC, AppConstants.resolveAccentPalette("dynamic", isDynamicSupported = true))
        assertEquals(AppConstants.ACCENT_QUIET_INK, AppConstants.resolveAccentPalette("dynamic", isDynamicSupported = false))
        assertEquals(AppConstants.ACCENT_QUIET_INK, AppConstants.resolveAccentPalette("emerald", isDynamicSupported = true))
        assertEquals(AppConstants.ACCENT_QUIET_INK, AppConstants.resolveAccentPalette(null, isDynamicSupported = true))
        assertEquals(AppConstants.ACCENT_QUIET_INK, AppConstants.resolveAccentPalette("neon", isDynamicSupported = true))
    }

    @Test
    fun resolveIconStyleHandlesValidAndFallbackCases() {
        assertEquals(AppConstants.ICON_STYLE_TONAL, AppConstants.resolveIconStyle("tonal"))
        assertEquals(AppConstants.ICON_STYLE_OUTLINED, AppConstants.resolveIconStyle("outlined"))
        assertEquals(AppConstants.ICON_STYLE_MINIMAL, AppConstants.resolveIconStyle("minimal"))
        assertEquals(AppConstants.ICON_STYLE_TONAL, AppConstants.resolveIconStyle(null))
        assertEquals(AppConstants.ICON_STYLE_TONAL, AppConstants.resolveIconStyle("invalid"))
    }

    @Test
    fun allTenCuratedColorSchemesMatchSpecHexAndPreserveStatusInvariants() {
        data class ExpectedPalette(
            val palette: String,
            val isDark: Boolean,
            val primary: Long,
            val onPrimary: Long,
            val primaryContainer: Long,
            val onPrimaryContainer: Long,
            val outline: Long
        )

        val matrix = listOf(
            ExpectedPalette(AppConstants.ACCENT_QUIET_INK, true, 0xFFF3F3F3, 0xFF000000, 0xFF1C1D20, 0xFFFFFFFF, 0xFF6B6B72),
            ExpectedPalette(AppConstants.ACCENT_QUIET_INK, false, 0xFF0B0B0D, 0xFFFFFFFF, 0xFFEEEEF0, 0xFF000000, 0xFF71717A),
            ExpectedPalette(AppConstants.ACCENT_TEAL, true, 0xFF2DD4BF, 0xFF042F2E, 0xFF113B38, 0xFFCCFBF1, 0xFF268C82),
            ExpectedPalette(AppConstants.ACCENT_TEAL, false, 0xFF0F766E, 0xFFFFFFFF, 0xFFCCFBF1, 0xFF115E59, 0xFF0D9488),
            ExpectedPalette(AppConstants.ACCENT_COBALT, true, 0xFF60A5FA, 0xFF0B1F3A, 0xFF172E54, 0xFFDBEAFE, 0xFF4B83CC),
            ExpectedPalette(AppConstants.ACCENT_COBALT, false, 0xFF1D4ED8, 0xFFFFFFFF, 0xFFDBEAFE, 0xFF1E3A8A, 0xFF2563EB),
            ExpectedPalette(AppConstants.ACCENT_AMBER, true, 0xFFFBBF24, 0xFF2B1803, 0xFF422808, 0xFFFEF3C7, 0xFFC28A1A),
            ExpectedPalette(AppConstants.ACCENT_AMBER, false, 0xFF9A5B00, 0xFFFFFFFF, 0xFFFEF3C7, 0xFF6B3D00, 0xFFB4690E),
            ExpectedPalette(AppConstants.ACCENT_PLUM, true, 0xFFC084FC, 0xFF230D38, 0xFF361A54, 0xFFF3E8FF, 0xFF9663CC),
            ExpectedPalette(AppConstants.ACCENT_PLUM, false, 0xFF7E22CE, 0xFFFFFFFF, 0xFFF3E8FF, 0xFF581C87, 0xFF9333EA)
        )

        matrix.forEach { expected ->
            val scheme = aladColorSchemeFor(isDark = expected.isDark, accentPalette = expected.palette)
            val label = "${expected.palette}/${if (expected.isDark) "dark" else "light"}"
            assertEquals("$label primary", Color(expected.primary), scheme.primary)
            assertEquals("$label onPrimary", Color(expected.onPrimary), scheme.onPrimary)
            assertEquals("$label primaryContainer", Color(expected.primaryContainer), scheme.primaryContainer)
            assertEquals("$label onPrimaryContainer", Color(expected.onPrimaryContainer), scheme.onPrimaryContainer)
            assertEquals("$label outline", Color(expected.outline), scheme.outline)

            val editorial = aladEditorialColorsFor(expected.isDark)
            if (expected.isDark) {
                assertEquals(EqDarkLiveEmerald, editorial.liveEmerald)
                assertEquals(EqDarkDangerStopCta, editorial.dangerStopCta)
            } else {
                assertEquals(EqLightLiveEmerald, editorial.liveEmerald)
                assertEquals(EqLightDangerStopCta, editorial.dangerStopCta)
            }
        }
    }

    @Test
    fun applyNightModeMaskClearsOldBitsWithoutCorruptingUiModeType() {
        val darkNormal = Configuration.UI_MODE_TYPE_NORMAL or Configuration.UI_MODE_NIGHT_YES
        val switchedToLight = LocaleHelper.applyNightModeMask(darkNormal, Configuration.UI_MODE_NIGHT_NO)
        assertEquals(Configuration.UI_MODE_NIGHT_NO, switchedToLight and Configuration.UI_MODE_NIGHT_MASK)
        assertEquals(Configuration.UI_MODE_TYPE_NORMAL, switchedToLight and Configuration.UI_MODE_TYPE_MASK)

        val switchedToDark = LocaleHelper.applyNightModeMask(switchedToLight, Configuration.UI_MODE_NIGHT_YES)
        assertEquals(Configuration.UI_MODE_NIGHT_YES, switchedToDark and Configuration.UI_MODE_NIGHT_MASK)
        assertEquals(Configuration.UI_MODE_TYPE_NORMAL, switchedToDark and Configuration.UI_MODE_TYPE_MASK)

        val unchangedOnUndefined = LocaleHelper.applyNightModeMask(switchedToDark, Configuration.UI_MODE_NIGHT_UNDEFINED)
        assertEquals(switchedToDark, unchangedOnUndefined)
    }
}

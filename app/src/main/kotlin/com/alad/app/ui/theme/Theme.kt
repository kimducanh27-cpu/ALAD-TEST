package com.alad.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.alad.app.core.config.AppConstants

@Immutable
data class EditorialColors(
    val liveEmerald: Color,
    val liveEmeraldDot: Color,
    val liveEmeraldContainer: Color,
    val onLiveEmeraldContainer: Color,
    val dangerStopCta: Color,
    val onDangerStopCta: Color,
    val outlineHairline: Color,
    val waveInkCore: Color,
    val waveInkMid: Color,
    val waveInkEdge: Color
)

@Immutable
data class SmoothPastelPalette(
    val canvas: Color,
    val card: Color,
    val cardBlush: Color,
    val cardPeach: Color,
    val ink: Color,
    val inkMuted: Color,
    val hairline: Color,
    val primaryPill: Color,
    val onPrimaryPill: Color,
    val peachAccent: Color,
    val coralText: Color
)

private val DarkEditorialColors = EditorialColors(
    liveEmerald = EqDarkLiveEmerald,
    liveEmeraldDot = EqDarkLiveEmerald,
    liveEmeraldContainer = EqDarkLiveEmeraldContainer,
    onLiveEmeraldContainer = EqDarkLiveEmerald,
    dangerStopCta = EqDarkDangerStopCta,
    onDangerStopCta = EqDarkOnDangerStopCta,
    outlineHairline = EqDarkOutlineHairline,
    waveInkCore = EqDarkWaveInkCore,
    waveInkMid = EqDarkWaveInkMid,
    waveInkEdge = EqDarkWaveInkEdge
)

private val LightEditorialColors = EditorialColors(
    liveEmerald = EqLightLiveEmerald,
    liveEmeraldDot = EqLightLiveEmeraldDot,
    liveEmeraldContainer = EqLightLiveEmeraldContainer,
    onLiveEmeraldContainer = EqLightOnLiveEmeraldContainer,
    dangerStopCta = EqLightDangerStopCta,
    onDangerStopCta = EqLightOnDangerStopCta,
    outlineHairline = EqLightOutlineHairline,
    waveInkCore = EqLightWaveInkCore,
    waveInkMid = EqLightWaveInkMid,
    waveInkEdge = EqLightWaveInkEdge
)

private val DarkSmoothPastelPalette = SmoothPastelPalette(
    canvas = SmoothDarkCanvas,
    card = SmoothDarkCard,
    cardBlush = SmoothDarkCardBlush,
    cardPeach = SmoothDarkCardPeach,
    ink = SmoothDarkInk,
    inkMuted = SmoothDarkInkMuted,
    hairline = SmoothDarkHairline,
    primaryPill = SmoothDarkPrimaryPill,
    onPrimaryPill = SmoothDarkOnPrimaryPill,
    peachAccent = SmoothDarkPeachAccent,
    coralText = SmoothDarkCoralText
)

private val LightSmoothPastelPalette = SmoothPastelPalette(
    canvas = SmoothLightCanvas,
    card = SmoothLightCard,
    cardBlush = SmoothLightCardBlush,
    cardPeach = SmoothLightCardPeach,
    ink = SmoothLightInk,
    inkMuted = SmoothLightInkMuted,
    hairline = SmoothLightHairline,
    primaryPill = SmoothLightPrimaryPill,
    onPrimaryPill = SmoothLightOnPrimaryPill,
    peachAccent = SmoothLightPeachAccent,
    coralText = SmoothLightCoralText
)

val LocalEditorialColors = staticCompositionLocalOf { DarkEditorialColors }
val LocalSmoothPastelColors = staticCompositionLocalOf { DarkSmoothPastelPalette }
val LocalIconStyle = staticCompositionLocalOf { AppConstants.ICON_STYLE_TONAL }

private val AladDarkColorScheme = darkColorScheme(
    primary = EqDarkPrimaryCta,
    onPrimary = EqDarkOnPrimaryCta,
    primaryContainer = EqDarkSurfaceElevated,
    onPrimaryContainer = EqDarkOnBackground,
    secondary = EqDarkOnSurfaceMuted,
    onSecondary = EqDarkBackground,
    secondaryContainer = EqDarkSurfaceVariant,
    onSecondaryContainer = EqDarkOnBackground,
    tertiary = EqDarkLiveEmerald,
    onTertiary = EqDarkBackground,
    tertiaryContainer = EqDarkLiveEmeraldContainer,
    onTertiaryContainer = EqDarkLiveEmerald,
    background = EqDarkBackground,
    onBackground = EqDarkOnBackground,
    surface = EqDarkBackground,
    onSurface = EqDarkOnBackground,
    surfaceVariant = EqDarkSurfaceVariant,
    onSurfaceVariant = EqDarkOnSurfaceMuted,
    surfaceContainerLowest = EqDarkBackground,
    surfaceContainerLow = EqDarkSurface,
    surfaceContainer = EqDarkSurface,
    surfaceContainerHigh = EqDarkSurfaceVariant,
    surfaceContainerHighest = EqDarkSurfaceElevated,
    outline = EqDarkOutlineStrong,
    outlineVariant = EqDarkOutlineHairline,
    error = EqDarkDangerStopCta,
    onError = EqDarkOnDangerStopCta,
    errorContainer = EqDarkErrorContainer,
    onErrorContainer = EqDarkOnErrorContainer,
    inverseSurface = EqDarkPrimaryCta,
    inverseOnSurface = EqDarkOnPrimaryCta,
    inversePrimary = EqLightPrimaryCta,
    scrim = EqDarkScrim
)

private val AladLightColorScheme = lightColorScheme(
    primary = EqLightPrimaryCta,
    onPrimary = EqLightOnPrimaryCta,
    primaryContainer = EqLightSurfaceVariant,
    onPrimaryContainer = EqLightOnBackground,
    secondary = EqLightOnSurfaceMuted,
    onSecondary = EqLightOnPrimaryCta,
    secondaryContainer = EqLightSurfaceVariant,
    onSecondaryContainer = EqLightOnBackground,
    tertiary = EqLightLiveEmerald,
    onTertiary = EqLightOnPrimaryCta,
    tertiaryContainer = EqLightLiveEmeraldContainer,
    onTertiaryContainer = EqLightOnLiveEmeraldContainer,
    background = EqLightBackground,
    onBackground = EqLightOnBackground,
    surface = EqLightBackground,
    onSurface = EqLightOnBackground,
    surfaceVariant = EqLightSurfaceVariant,
    onSurfaceVariant = EqLightOnSurfaceMuted,
    surfaceContainerLowest = EqLightBackground,
    surfaceContainerLow = EqLightSurface,
    surfaceContainer = EqLightSurface,
    surfaceContainerHigh = EqLightSurfaceVariant,
    surfaceContainerHighest = EqLightSurfaceElevated,
    outline = EqLightOutlineStrong,
    outlineVariant = EqLightOutlineHairline,
    error = EqLightDangerStopCta,
    onError = EqLightOnDangerStopCta,
    errorContainer = EqLightErrorContainer,
    onErrorContainer = EqLightOnErrorContainer,
    inverseSurface = EqLightPrimaryCta,
    inverseOnSurface = EqLightOnPrimaryCta,
    inversePrimary = EqDarkPrimaryCta,
    scrim = EqLightScrim
)

fun resolveIsDarkTheme(themeMode: String, systemIsDark: Boolean): Boolean {
    return when (AppConstants.resolveThemeMode(themeMode)) {
        AppConstants.THEME_DARK -> true
        AppConstants.THEME_LIGHT -> false
        AppConstants.THEME_SYSTEM -> systemIsDark
        else -> true
    }
}

fun aladEditorialColorsFor(isDark: Boolean): EditorialColors {
    return if (isDark) DarkEditorialColors else LightEditorialColors
}

fun aladSmoothPastelColorsFor(isDark: Boolean): SmoothPastelPalette {
    return if (isDark) DarkSmoothPastelPalette else LightSmoothPastelPalette
}

fun aladColorSchemeFor(isDark: Boolean, accentPalette: String): ColorScheme {
    val base = if (isDark) AladDarkColorScheme else AladLightColorScheme
    return when (AppConstants.resolveAccentPalette(accentPalette, isDynamicSupported = false)) {
        AppConstants.ACCENT_TEAL -> if (isDark) {
            base.copy(
                primary = AccentTealDarkPrimary,
                onPrimary = AccentTealDarkOnPrimary,
                primaryContainer = AccentTealDarkPrimaryContainer,
                onPrimaryContainer = AccentTealDarkOnPrimaryContainer,
                outline = AccentTealDarkOutline
            )
        } else {
            base.copy(
                primary = AccentTealLightPrimary,
                onPrimary = AccentTealLightOnPrimary,
                primaryContainer = AccentTealLightPrimaryContainer,
                onPrimaryContainer = AccentTealLightOnPrimaryContainer,
                outline = AccentTealLightOutline
            )
        }
        AppConstants.ACCENT_COBALT -> if (isDark) {
            base.copy(
                primary = AccentCobaltDarkPrimary,
                onPrimary = AccentCobaltDarkOnPrimary,
                primaryContainer = AccentCobaltDarkPrimaryContainer,
                onPrimaryContainer = AccentCobaltDarkOnPrimaryContainer,
                outline = AccentCobaltDarkOutline
            )
        } else {
            base.copy(
                primary = AccentCobaltLightPrimary,
                onPrimary = AccentCobaltLightOnPrimary,
                primaryContainer = AccentCobaltLightPrimaryContainer,
                onPrimaryContainer = AccentCobaltLightOnPrimaryContainer,
                outline = AccentCobaltLightOutline
            )
        }
        AppConstants.ACCENT_AMBER -> if (isDark) {
            base.copy(
                primary = AccentAmberDarkPrimary,
                onPrimary = AccentAmberDarkOnPrimary,
                primaryContainer = AccentAmberDarkPrimaryContainer,
                onPrimaryContainer = AccentAmberDarkOnPrimaryContainer,
                outline = AccentAmberDarkOutline
            )
        } else {
            base.copy(
                primary = AccentAmberLightPrimary,
                onPrimary = AccentAmberLightOnPrimary,
                primaryContainer = AccentAmberLightPrimaryContainer,
                onPrimaryContainer = AccentAmberLightOnPrimaryContainer,
                outline = AccentAmberLightOutline
            )
        }
        AppConstants.ACCENT_PLUM -> if (isDark) {
            base.copy(
                primary = AccentPlumDarkPrimary,
                onPrimary = AccentPlumDarkOnPrimary,
                primaryContainer = AccentPlumDarkPrimaryContainer,
                onPrimaryContainer = AccentPlumDarkOnPrimaryContainer,
                outline = AccentPlumDarkOutline
            )
        } else {
            base.copy(
                primary = AccentPlumLightPrimary,
                onPrimary = AccentPlumLightOnPrimary,
                primaryContainer = AccentPlumLightPrimaryContainer,
                onPrimaryContainer = AccentPlumLightOnPrimaryContainer,
                outline = AccentPlumLightOutline
            )
        }
        else -> base
    }
}

@Composable
fun ALADTheme(
    themeMode: String = AppConstants.THEME_DARK,
    accentPalette: String = AppConstants.ACCENT_QUIET_INK,
    iconStyle: String = AppConstants.ICON_STYLE_TONAL,
    systemDarkOverride: Boolean? = null,
    content: @Composable () -> Unit
) {
    val systemIsDark = systemDarkOverride ?: isSystemInDarkTheme()
    val isDark = resolveIsDarkTheme(themeMode, systemIsDark)
    val isDynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val resolvedAccent = AppConstants.resolveAccentPalette(accentPalette, isDynamicSupported)
    val resolvedIconStyle = AppConstants.resolveIconStyle(iconStyle)

    val context = LocalContext.current
    val colorScheme = if (resolvedAccent == AppConstants.ACCENT_DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        aladColorSchemeFor(isDark = isDark, accentPalette = resolvedAccent)
    }
    val editorialColors = aladEditorialColorsFor(isDark)
    val smoothPastelColors = aladSmoothPastelColorsFor(isDark)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val viewContext = view.context
            if (viewContext is Activity) {
                val window = viewContext.window
                @Suppress("DEPRECATION")
                window.statusBarColor = smoothPastelColors.canvas.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !isDark
            }
        }
    }

    CompositionLocalProvider(
        LocalEditorialColors provides editorialColors,
        LocalSmoothPastelColors provides smoothPastelColors,
        LocalIconStyle provides resolvedIconStyle
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ALADTypography,
            shapes = ALADShapes,
            content = content
        )
    }
}

package com.revsic.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.isSystemInDarkTheme

enum class AppThemeMode { SYSTEM, DARK, LIGHT }

/**
 * Carbon Pulse: semantic colours for RevSic's music-first interface.
 * Keep chart identities stable even if Material component roles evolve.
 */
internal object RevSicColors {
    val carbon = Color(0xFF20251A)
    val deepCarbon = Color(0xFF171B13)
    val elevatedSurface = Color(0xFF2B3223)
    val softSurface = Color(0xFF343D2B)
    val chartreuse = Color(0xFFB6D957)
    val coral = Color(0xFFF08A55)
    val cyan = Color(0xFF55CFC5)
    val sonicBlue = Color(0xFF72A7E8)
    val ivory = Color(0xFFF4F0E8)
    val mutedSage = Color(0xFFB5BBAA)
    val subtleSage = Color(0xFF879078)
    val border = Color(0xFF56604A)
    val error = Color(0xFFFF8A80)
}

private val CarbonPulseDark = darkColorScheme(
    primary = RevSicColors.chartreuse,
    onPrimary = RevSicColors.carbon,
    primaryContainer = RevSicColors.elevatedSurface,
    onPrimaryContainer = RevSicColors.ivory,
    secondary = RevSicColors.coral,
    onSecondary = RevSicColors.carbon,
    secondaryContainer = RevSicColors.softSurface,
    onSecondaryContainer = RevSicColors.ivory,
    tertiary = RevSicColors.cyan,
    onTertiary = RevSicColors.carbon,
    tertiaryContainer = RevSicColors.elevatedSurface,
    onTertiaryContainer = RevSicColors.ivory,
    background = RevSicColors.deepCarbon,
    onBackground = RevSicColors.ivory,
    surface = RevSicColors.carbon,
    onSurface = RevSicColors.ivory,
    surfaceVariant = RevSicColors.elevatedSurface,
    onSurfaceVariant = RevSicColors.mutedSage,
    surfaceContainerLowest = RevSicColors.deepCarbon,
    surfaceContainerLow = RevSicColors.carbon,
    surfaceContainer = RevSicColors.elevatedSurface,
    surfaceContainerHigh = RevSicColors.softSurface,
    surfaceContainerHighest = Color(0xFF414B35),
    outline = RevSicColors.subtleSage,
    outlineVariant = RevSicColors.border,
    error = RevSicColors.error,
    onError = RevSicColors.carbon,
    inversePrimary = RevSicColors.carbon,
)

private val CarbonPulseLight = lightColorScheme(
    primary = Color(0xFF526D1D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE5EFCB),
    onPrimaryContainer = RevSicColors.carbon,
    secondary = Color(0xFFB75B2A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE4D4),
    onSecondaryContainer = RevSicColors.carbon,
    tertiary = Color(0xFF087C73),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD8F1EC),
    onTertiaryContainer = RevSicColors.carbon,
    background = RevSicColors.ivory,
    onBackground = RevSicColors.carbon,
    surface = Color(0xFFFAF8F2),
    onSurface = RevSicColors.carbon,
    surfaceVariant = Color(0xFFE5E8DA),
    onSurfaceVariant = Color(0xFF505846),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F4EC),
    surfaceContainer = Color(0xFFF0F0E6),
    surfaceContainerHigh = Color(0xFFE9EBDD),
    surfaceContainerHighest = Color(0xFFE1E5D5),
    outline = Color(0xFF707A62),
    outlineVariant = Color(0xFFBEC6AE),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    inversePrimary = RevSicColors.chartreuse,
)

@Composable
internal fun RevSicTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    MaterialTheme(
        colorScheme = if (darkTheme) CarbonPulseDark else CarbonPulseLight,
        content = content,
    )
}

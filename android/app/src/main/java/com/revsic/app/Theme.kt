package com.revsic.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.isSystemInDarkTheme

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
    primaryContainer = RevSicColors.softSurface,
    onPrimaryContainer = Color(0xFFE5F4B8),
    secondary = RevSicColors.coral,
    onSecondary = RevSicColors.carbon,
    secondaryContainer = Color(0xFF493323),
    onSecondaryContainer = Color(0xFFFFDCC7),
    tertiary = RevSicColors.cyan,
    onTertiary = RevSicColors.carbon,
    tertiaryContainer = Color(0xFF1F4541),
    onTertiaryContainer = Color(0xFFB8F2EC),
    background = RevSicColors.deepCarbon,
    onBackground = RevSicColors.ivory,
    surface = RevSicColors.carbon,
    onSurface = RevSicColors.ivory,
    surfaceVariant = RevSicColors.softSurface,
    onSurfaceVariant = RevSicColors.mutedSage,
    surfaceContainerLowest = RevSicColors.deepCarbon,
    surfaceContainerLow = RevSicColors.carbon,
    surfaceContainer = RevSicColors.elevatedSurface,
    surfaceContainerHigh = RevSicColors.softSurface,
    surfaceContainerHighest = Color(0xFF414A35),
    outline = RevSicColors.subtleSage,
    outlineVariant = RevSicColors.border,
    error = RevSicColors.error,
    onError = RevSicColors.carbon,
    inversePrimary = Color(0xFF536B24),
)

private val CarbonPulseLight = lightColorScheme(
    primary = Color(0xFF526D1D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9EBAA),
    onPrimaryContainer = Color(0xFF182300),
    secondary = Color(0xFF99501F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDCC7),
    onSecondaryContainer = Color(0xFF321300),
    tertiary = Color(0xFF006B64),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF9DF2E9),
    onTertiaryContainer = Color(0xFF00201D),
    background = Color(0xFFF4F0E8),
    onBackground = Color(0xFF20251A),
    surface = Color(0xFFFAF8F2),
    onSurface = Color(0xFF20251A),
    surfaceVariant = Color(0xFFE5E8DA),
    onSurfaceVariant = Color(0xFF505846),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F0E6),
    surfaceContainer = Color(0xFFE9EBDD),
    surfaceContainerHigh = Color(0xFFE1E5D5),
    surfaceContainerHighest = Color(0xFFD8DECA),
    outline = Color(0xFF707A62),
    outlineVariant = Color(0xFFBEC6AE),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    inversePrimary = Color(0xFFB6D957),
)

@Composable
internal fun RevSicTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) CarbonPulseDark else CarbonPulseLight,
        content = content,
    )
}

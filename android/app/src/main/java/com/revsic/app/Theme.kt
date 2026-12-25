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
    primaryContainer = Color(0xFFE5EDCB),
    onPrimaryContainer = RevSicColors.carbon,
    secondary = RevSicColors.coral,
    onSecondary = RevSicColors.carbon,
    secondaryContainer = Color(0xFFFFE4D4),
    onSecondaryContainer = RevSicColors.carbon,
    tertiary = RevSicColors.cyan,
    onTertiary = RevSicColors.carbon,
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
    inversePrimary = Color(0xFF526D1D),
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
    background = RevSicColors.ivory,
    onBackground = RevSicColors.carbon,
    surface = Color(0xFFFAF8F2),
    onSurface = RevSicColors.carbon,
    surfaceVariant = Color(0xFFE5E8DA),
    onSurfaceVariant = Color(0xFF505846),
    surfaceContainerLowest = Color.White,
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

package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = TealPrimary,
    onPrimary = Color.White,
    primaryContainer = TealContainer,
    onPrimaryContainer = OnTealContainer,
    secondary = IndigoAccent,
    onSecondary = Color.White,
    secondaryContainer = IndigoContainer,
    onSecondaryContainer = OnIndigoContainer,
    tertiary = AmberWarm,
    onTertiary = Color.White,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = OnAmberContainer,
    background = OffWhiteBg,
    onBackground = DeepNavy,
    surface = CrispSurface,
    onSurface = DeepNavy,
    surfaceVariant = SoftSurfaceVariant,
    onSurfaceVariant = SlateSecondary,
    outline = OutlineSubtle,
    error = ErrorCrimson,
    onError = Color.White,
    errorContainer = ErrorContainerLight
)

private val DarkColors = darkColorScheme(
    primary = DarkTealPrimary,
    onPrimary = DarkBg,
    primaryContainer = DarkTealContainer,
    onPrimaryContainer = TealContainer,
    secondary = DarkIndigoAccent,
    onSecondary = DarkBg,
    secondaryContainer = DarkIndigoContainer,
    onSecondaryContainer = IndigoContainer,
    tertiary = AmberContainer,
    onTertiary = OnAmberContainer,
    tertiaryContainer = AmberWarm,
    onTertiaryContainer = AmberContainer,
    background = DarkBg,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkTextSecondary,
    outline = Color(0xFF334155),
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF450A0A)
)

@Composable
fun CareerHubTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = CareerHubTypography,
        shapes = CareerHubShapes,
        content = content
    )
}

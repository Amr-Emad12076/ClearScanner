package com.clearscanner.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class ClearScannerAccentColors(
    val textAccent: Color,
    val isDark: Boolean,
)

val LocalClearScannerAccents = staticCompositionLocalOf {
    ClearScannerAccentColors(
        textAccent = EmeraldOnDarkTextAccent,
        isDark = true,
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = EmeraldPrimaryDark,
    onPrimary = EmeraldOnPrimaryDark,
    primaryContainer = EmeraldContainerDark,
    onPrimaryContainer = EmeraldOnContainerDark,
    secondary = EmeraldOnDarkTextAccent,
    onSecondary = EmeraldOnPrimaryDark,
    background = EmeraldDarkBackground,
    onBackground = EmeraldDarkTextPrimary,
    surface = EmeraldDarkSurface,
    onSurface = EmeraldDarkTextPrimary,
    surfaceVariant = EmeraldDarkSurfaceVariant,
    onSurfaceVariant = EmeraldDarkTextSecondary,
    outline = EmeraldDarkBorder,
    outlineVariant = EmeraldDarkBorder,
    error = ErrorDark,
    onError = OnErrorDark,
)

private val LightColorScheme = lightColorScheme(
    primary = EmeraldPrimaryLight,
    onPrimary = EmeraldOnPrimaryLight,
    primaryContainer = EmeraldContainerLight,
    onPrimaryContainer = EmeraldOnContainerLight,
    secondary = EmeraldPrimaryLight,
    onSecondary = EmeraldOnPrimaryLight,
    background = EmeraldLightBackground,
    onBackground = EmeraldLightTextPrimary,
    surface = EmeraldLightSurface,
    onSurface = EmeraldLightTextPrimary,
    surfaceVariant = EmeraldLightSurfaceVariant,
    onSurfaceVariant = EmeraldLightTextSecondary,
    outline = EmeraldLightBorder,
    outlineVariant = EmeraldLightBorder,
    error = ErrorLight,
    onError = OnErrorLight,
)

@Composable
fun ClearScannerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val accents = ClearScannerAccentColors(
        textAccent = if (darkTheme) EmeraldOnDarkTextAccent else EmeraldPrimaryLight,
        isDark = darkTheme,
    )

    CompositionLocalProvider(LocalClearScannerAccents provides accents) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ClearScannerTypography,
            content = content,
        )
    }
}

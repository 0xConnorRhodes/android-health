package com.connor.health.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Green,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD1F4E5),
    onPrimaryContainer = GreenDark,
    secondary = Green,
    background = Background,
    onBackground = OnSurface,
    surface = Surface,
    onSurface = OnSurface,
    surfaceVariant = Color(0xFFF1F3F5),
    outline = Border,
)

private val DarkColors = darkColorScheme(
    primary = GreenLight,
    onPrimary = Color.Black,
    primaryContainer = GreenDark,
    onPrimaryContainer = Color(0xFFB7F0D6),
    secondary = GreenLight,
    background = Color(0xFF101317),
    onBackground = Color(0xFFE4E6ED),
    surface = Color(0xFF1A1D27),
    onSurface = Color(0xFFE4E6ED),
    surfaceVariant = Color(0xFF242836),
    outline = Color(0xFF333A47),
)

@Composable
fun HealthTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}

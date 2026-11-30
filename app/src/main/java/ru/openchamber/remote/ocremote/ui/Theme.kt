package ru.openchamber.remote.ocremote.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val BrandViolet = Color(0xFF6C5CE7)
private val BrandTeal = Color(0xFF0FA3A3)

private val DarkColors = darkColorScheme(
    primary = BrandViolet,
    onPrimary = Color.White,
    secondary = BrandTeal,
    onSecondary = Color.White,
    background = Color(0xFF100F0F),
    onBackground = Color(0xFFF1ECEC),
    surface = Color(0xFF1A1919),
    onSurface = Color(0xFFF1ECEC),
    surfaceVariant = Color(0xFF252424),
    onSurfaceVariant = Color(0xFFC9C5C5),
    outline = Color(0xFF3A3939),
    error = Color(0xFFE5675F),
)

private val LightColors = lightColorScheme(
    primary = BrandViolet,
    onPrimary = Color.White,
    secondary = BrandTeal,
    onSecondary = Color.White,
    background = Color(0xFFF6F6FB),
    surface = Color.White,
)

@Composable
fun OpenChamberTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(colorScheme = colors, content = content)
}

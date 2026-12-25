package io.github.antigravityisland.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = Color(0xFF062042),
    primaryContainer = Color(0xFF173A6E),
    onPrimaryContainer = Color(0xFFDCEBFF),
    secondary = Color(0xFFFFB74D),
    tertiary = Color(0xFF4ADE80),
    background = Color(0xFF0A0F18),
    surface = Color(0xFF111827),
    surfaceVariant = Color(0xFF1E293B),
    onBackground = Color(0xFFE5EDF9),
    onSurface = Color(0xFFE5EDF9),
    onSurfaceVariant = Color(0xFF94A3B8),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1A73E8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBFF),
    onPrimaryContainer = Color(0xFF09326C),
    secondary = Color(0xFFD97706),
    tertiary = Color(0xFF059669),
    background = Color(0xFFF3F6FB),
    surface = Color.White,
    surfaceVariant = Color(0xFFE7EEF8),
    onBackground = Color(0xFF0F172A),
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF475569),
)

@Composable
fun AntigravityIslandTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}

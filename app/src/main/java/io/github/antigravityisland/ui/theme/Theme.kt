package io.github.antigravityisland.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Restrained HyperOS-style neutral surfaces with a single sparse blue accent.
private val DarkColors = darkColorScheme(
    primary = Color(0xFF4C8DFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E293B),
    onPrimaryContainer = Color(0xFFE5EEFF),
    secondary = Color(0xFFE6A23C),
    tertiary = Color(0xFF34C759),
    background = Color(0xFF0B0B0D),
    surface = Color(0xFF161619),
    surfaceVariant = Color(0xFF232327),
    outlineVariant = Color(0xFF2A2A2F),
    onBackground = Color(0xFFF2F2F5),
    onSurface = Color(0xFFF2F2F5),
    onSurfaceVariant = Color(0xFF8E8E95),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1D6BFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEBF2FF),
    onPrimaryContainer = Color(0xFF123B8A),
    secondary = Color(0xFFD97706),
    tertiary = Color(0xFF16A34A),
    background = Color(0xFFF4F5F7),
    surface = Color.White,
    surfaceVariant = Color(0xFFECEEF2),
    outlineVariant = Color(0xFFE4E6EB),
    onBackground = Color(0xFF111214),
    onSurface = Color(0xFF111214),
    onSurfaceVariant = Color(0xFF6B7078),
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

package io.github.antigravityisland.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// HyperOS / Miuix color tokens (OLED black dark mode, crisp #F7F7F7 light canvas, #3482FF accent)
object MiuixColors {
    val LightBackground = Color(0xFFF7F7F7)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceSecondary = Color(0xFFF0F0F0)
    val LightPrimary = Color(0xFF3482FF)
    val LightPrimaryContainer = Color(0xFFE8F1FF)
    val LightOnSurface = Color(0xFF191919)
    val LightOnSurfaceSecondary = Color(0xFF8A8A8E)
    val LightDivider = Color(0xFFECECEC)

    val DarkBackground = Color(0xFF000000)
    val DarkSurface = Color(0xFF1A1A1C)
    val DarkSurfaceSecondary = Color(0xFF2C2C2E)
    val DarkPrimary = Color(0xFF277AF7)
    val DarkPrimaryContainer = Color(0xFF162840)
    val DarkOnSurface = Color(0xFFE6E6E8)
    val DarkOnSurfaceSecondary = Color(0xFF7D7D82)
    val DarkDivider = Color(0xFF2C2C2F)

    val SuccessGreen = Color(0xFF30C85E)
    val WarningAmber = Color(0xFFFF9F0A)
}

private val DarkColors = darkColorScheme(
    primary = MiuixColors.DarkPrimary,
    onPrimary = Color.White,
    primaryContainer = MiuixColors.DarkPrimaryContainer,
    onPrimaryContainer = Color(0xFF9DC3FF),
    secondary = MiuixColors.WarningAmber,
    tertiary = MiuixColors.SuccessGreen,
    background = MiuixColors.DarkBackground,
    surface = MiuixColors.DarkSurface,
    surfaceVariant = MiuixColors.DarkSurfaceSecondary,
    outlineVariant = MiuixColors.DarkDivider,
    onBackground = MiuixColors.DarkOnSurface,
    onSurface = MiuixColors.DarkOnSurface,
    onSurfaceVariant = MiuixColors.DarkOnSurfaceSecondary,
)

private val LightColors = lightColorScheme(
    primary = MiuixColors.LightPrimary,
    onPrimary = Color.White,
    primaryContainer = MiuixColors.LightPrimaryContainer,
    onPrimaryContainer = MiuixColors.LightPrimary,
    secondary = MiuixColors.WarningAmber,
    tertiary = MiuixColors.SuccessGreen,
    background = MiuixColors.LightBackground,
    surface = MiuixColors.LightSurface,
    surfaceVariant = MiuixColors.LightSurfaceSecondary,
    outlineVariant = MiuixColors.LightDivider,
    onBackground = MiuixColors.LightOnSurface,
    onSurface = MiuixColors.LightOnSurface,
    onSurfaceVariant = MiuixColors.LightOnSurfaceSecondary,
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

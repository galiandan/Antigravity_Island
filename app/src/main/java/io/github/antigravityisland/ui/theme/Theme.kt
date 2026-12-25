package io.github.antigravityisland.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

object StatusAccents {
    val Success = Color(0xFF2DC653)
    val Warning = Color(0xFFFF9F0A)
}

@Composable
fun AntigravityIslandTheme(
    content: @Composable () -> Unit,
) {
    val controller = remember { ThemeController(ColorSchemeMode.System) }
    MiuixTheme(
        controller = controller,
        content = content,
    )
}

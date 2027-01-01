package com.bspblueprint.kaiyedu.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBg = Color(0xFF121316)
val SurfaceDark = Color(0xFF1C1E23)
val SurfaceElevated = Color(0xFF252830)
val CobaltBlue = Color(0xFF2563EB)
val SkyAccent = Color(0xFF3B82F6)
val TextPrimary = Color(0xFFF3F4F6)
val TextSecondary = Color(0xFF9CA3AF)

private val KaiyeduDarkColors = darkColorScheme(
    primary = CobaltBlue,
    onPrimary = Color.White,
    secondary = SkyAccent,
    background = ObsidianBg,
    surface = SurfaceDark,
    surfaceVariant = SurfaceElevated,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    onSurfaceVariant = TextSecondary
)

@Composable
fun KaiyeduTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KaiyeduDarkColors,
        content = content
    )
}

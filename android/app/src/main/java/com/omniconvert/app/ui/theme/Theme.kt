package com.omniconvert.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val StudioBg = Color(0xFF000000)
val StudioSurface = Color(0xFF0A0A0A)
val StudioSurface2 = Color(0xFF141412)
val StudioBorder = Color(0xFF24241C)
val StudioAccent = Color(0xFFFFFF5E)
val StudioCyan = Color(0xFFD8D842)
val StudioSuccess = Color(0xFF10B981)
val StudioText = Color(0xFFF7F7F0)
val StudioMuted = Color(0xFF9F9F92)

private val DarkColors = darkColorScheme(
    primary = StudioAccent,
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF2B2B12),
    onPrimaryContainer = StudioAccent,
    secondary = StudioCyan,
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF242412),
    onSecondaryContainer = StudioAccent,
    tertiary = StudioSuccess,
    background = StudioBg,
    onBackground = StudioText,
    surface = StudioSurface,
    onSurface = StudioText,
    surfaceVariant = StudioSurface2,
    onSurfaceVariant = StudioMuted,
    surfaceContainerLow = StudioSurface,
    surfaceContainer = StudioSurface2,
    surfaceContainerHigh = Color(0xFF1C1C18),
    outline = StudioBorder
)

@Composable
fun OmniConvertTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}

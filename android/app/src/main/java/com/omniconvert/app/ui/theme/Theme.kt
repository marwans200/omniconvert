package com.omniconvert.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val StudioBg = Color(0xFF070709)
val StudioSurface = Color(0xFF101014)
val StudioSurface2 = Color(0xFF1A1A20)
val StudioAccent = Color(0xFFFACC15)
val StudioCyan = Color(0xFFF59E0B)
val StudioSuccess = Color(0xFF22C55E)
val StudioText = Color(0xFFFAFAFA)
val StudioMuted = Color(0xFFA1A1AA)

private val DarkColors = darkColorScheme(
    primary = StudioAccent,
    secondary = StudioCyan,
    tertiary = StudioSuccess,
    background = StudioBg,
    surface = StudioSurface,
    surfaceVariant = StudioSurface2,
    onPrimary = Color(0xFF09090B),
    onSecondary = Color(0xFF09090B),
    onBackground = StudioText,
    onSurface = StudioText,
    onSurfaceVariant = StudioMuted,
    primaryContainer = Color(0xFF3A2E07),
    onPrimaryContainer = Color(0xFFFDE047),
    secondaryContainer = Color(0xFF2D2508),
    onSecondaryContainer = Color(0xFFFDE047)
)

@Composable
fun OmniConvertTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}

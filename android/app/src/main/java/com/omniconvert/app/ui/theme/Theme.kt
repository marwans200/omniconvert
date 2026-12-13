package com.omniconvert.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val StudioBg = Color(0xFF000000)
val StudioSurface = Color(0xFF0D0D0D)
val StudioSurface2 = Color(0xFF161616)
val StudioAccent = Color(0xFFFFFF5E)
val StudioCyan = Color(0xFFFFFF5E)
val StudioSuccess = Color(0xFF22C55E)
val StudioText = Color(0xFFFFFFFF)
val StudioMuted = Color(0xFFA3A3A3)

private val DarkColors = darkColorScheme(
    primary = StudioAccent,
    secondary = StudioAccent,
    tertiary = StudioSuccess,
    background = StudioBg,
    surface = StudioSurface,
    surfaceVariant = StudioSurface2,
    onPrimary = Color(0xFF000000),
    onSecondary = Color(0xFF000000),
    onBackground = StudioText,
    onSurface = StudioText,
    onSurfaceVariant = StudioMuted,
    primaryContainer = Color(0xFF24240B),
    onPrimaryContainer = StudioAccent,
    secondaryContainer = Color(0xFF24240B),
    onSecondaryContainer = StudioAccent
)

@Composable
fun OmniConvertTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}

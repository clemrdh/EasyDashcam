package com.juanm.easydashcam.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF006B63),
    onPrimary = Color.White,
    secondaryContainer = Color(0xFFC7F3E9),
    onSecondaryContainer = Color(0xFF004D47),
    background = Color(0xFFF9FBFB),
    surface = Color(0xFFF9FBFB),
    surfaceContainer = Color(0xFFEBF2F3),
    surfaceContainerHigh = Color(0xFFE2ECED),
    onSurface = Color(0xFF11232A),
    onSurfaceVariant = Color(0xFF405963)
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFF63E2CB),
    onPrimary = Color(0xFF072F30),
    secondaryContainer = Color(0xFF15433F),
    onSecondaryContainer = Color(0xFF92F3DE),
    background = Color(0xFF0C131B),
    surface = Color(0xFF0C131B),
    surfaceContainer = Color(0xFF16232D),
    surfaceContainerHigh = Color(0xFF20313D),
    onSurface = Color(0xFFF0F6F7),
    onSurfaceVariant = Color(0xFFB3C6CC)
)

@Composable
fun EasyDashcamTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content
    )
}

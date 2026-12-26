package com.felixwrn.wrnchat.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

val Ink = Color(0xFF121316)
val Plate = Color(0xFF1E2025)
val PlateHigh = Color(0xFF2A2D34)
val Warn = Color(0xFFFFC800)
val Paper = Color(0xFFF6F4EC)
val Muted = Color(0xFFB9BDC4)
val LinkBlue = Color(0xFF6CB8FF)
val Danger = Color(0xFFFF8A80)

@Composable
fun WrnTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Warn, onPrimary = Ink, secondary = Warn, onSecondary = Ink,
        primaryContainer = Warn, onPrimaryContainer = Ink,
        secondaryContainer = PlateHigh, onSecondaryContainer = Paper,
        background = Ink, onBackground = Paper, surface = Ink, onSurface = Paper,
        surfaceVariant = Plate, onSurfaceVariant = Muted, outline = Color(0xFF7A7F89), outlineVariant = PlateHigh,
        surfaceContainerLowest = Ink, surfaceContainerLow = Plate, surfaceContainer = Plate,
        surfaceContainerHigh = PlateHigh, surfaceContainerHighest = PlateHigh, error = Danger,
    ),
    // Ohne Material-Surface wäre Text sonst schwarz auf schwarz
    content = { CompositionLocalProvider(LocalContentColor provides Paper, content = content) },
)

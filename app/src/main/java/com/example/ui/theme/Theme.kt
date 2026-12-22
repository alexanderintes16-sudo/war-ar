package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val StrikeArColorScheme =
  darkColorScheme(
    primary = TacticalCyan,
    onPrimary = ObsidianBg,
    secondary = TacticalAmber,
    onSecondary = ObsidianBg,
    tertiary = TacticalBlue,
    onTertiary = TacticalText,
    background = ObsidianBg,
    onBackground = TacticalText,
    surface = TacticalSurface,
    onSurface = TacticalText,
    surfaceVariant = TacticalSurfaceHigh,
    onSurfaceVariant = TacticalMuted,
    error = TacticalRed,
    onError = TacticalText,
    outline = TacticalOutline,
  )

@Composable
fun MyApplicationTheme(
  content: @Composable () -> Unit,
) {
  MaterialTheme(colorScheme = StrikeArColorScheme, typography = Typography, content = content)
}

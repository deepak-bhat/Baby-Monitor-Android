package com.babymonitor.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Colors = darkColorScheme(
    primary = Color(0xFF9FA8FF),
    onPrimary = Color(0xFF10132E),
    secondary = Color(0xFF80CBC4),
    background = Color(0xFF0E1018),
    onBackground = Color(0xFFE6E6EE),
    surface = Color(0xFF181B27),
    onSurface = Color(0xFFE6E6EE),
    surfaceVariant = Color(0xFF232738),
    onSurfaceVariant = Color(0xFFB8BBCC),
    error = Color(0xFFFF8A80),
)

@Composable
fun BabyMonitorTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}

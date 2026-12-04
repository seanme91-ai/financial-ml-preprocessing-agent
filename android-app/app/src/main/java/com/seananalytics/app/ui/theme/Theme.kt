package com.seananalytics.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val NavyBackground = Color(0xFF0B1220)
val NavySurface = Color(0xFF121C2E)
val NavySurfaceHigh = Color(0xFF1A2740)
val ElectricBlue = Color(0xFF38BDF8)
val EmeraldUp = Color(0xFF22C55E)
val CoralDown = Color(0xFFF43F5E)
val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)
val SubtleBorder = Color(0xFF24344D)

// 13 distinct high-contrast colors for multi-line financial charts
val ChartPalette = listOf(
    Color(0xFF38BDF8), // Sky Blue
    Color(0xFFF59E0B), // Amber
    Color(0xFF22C55E), // Emerald
    Color(0xFFF43F5E), // Rose
    Color(0xFFA855F7), // Purple
    Color(0xFF14B8A6), // Teal
    Color(0xFFFB923C), // Orange
    Color(0xFFEC4899), // Pink
    Color(0xFF84CC16), // Lime
    Color(0xFF6366F1), // Indigo
    Color(0xFFEAB308), // Yellow
    Color(0xFF06B6D4), // Cyan
    Color(0xFFE879F9)  // Fuchsia
)

private val DarkFinanceScheme = darkColorScheme(
    primary = ElectricBlue,
    onPrimary = Color(0xFF042030),
    primaryContainer = Color(0xFF0E3A54),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = EmeraldUp,
    onSecondary = Color(0xFF032210),
    background = NavyBackground,
    onBackground = TextPrimary,
    surface = NavySurface,
    onSurface = TextPrimary,
    surfaceVariant = NavySurfaceHigh,
    onSurfaceVariant = TextSecondary,
    outline = SubtleBorder
)

@Composable
fun SeanAnalyticsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkFinanceScheme,
        content = content
    )
}

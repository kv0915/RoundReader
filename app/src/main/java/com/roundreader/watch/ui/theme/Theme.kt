package com.roundreader.watch.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object RoundColors {
    val PureBlack = Color(0xFF000000)
    val SurfaceDark = Color(0xFF0E1116)
    val SurfaceElevated = Color(0xFF151922)
    val BorderSubtle = Color(0xFF222834)
    val ReadingText = Color(0xFFD8D8D8)
    val TextPrimary = Color(0xFFE6E2D8)
    val TextSecondary = Color(0xFF8A909A)
    val AccentAmber = Color(0xFFB89F7A)
    val AccentCyan = Color(0xFF6B8E9B)
    val DangerMuted = Color(0xFFA86464)
}

private val RoundDarkColorScheme = darkColorScheme(
    primary = RoundColors.AccentAmber,
    onPrimary = RoundColors.PureBlack,
    secondary = RoundColors.AccentCyan,
    onSecondary = RoundColors.PureBlack,
    background = RoundColors.PureBlack,
    onBackground = RoundColors.ReadingText,
    surface = RoundColors.SurfaceDark,
    onSurface = RoundColors.TextPrimary,
    surfaceVariant = RoundColors.SurfaceElevated,
    onSurfaceVariant = RoundColors.TextSecondary,
    outline = RoundColors.BorderSubtle
)

private val RoundTypography = Typography(
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.Medium,
        color = RoundColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        color = RoundColors.ReadingText
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = RoundColors.TextSecondary
    )
)

@Composable
fun RoundReaderTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RoundDarkColorScheme,
        typography = RoundTypography,
        content = content
    )
}

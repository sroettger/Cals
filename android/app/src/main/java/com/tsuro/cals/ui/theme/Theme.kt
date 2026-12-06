package com.tsuro.cals.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Weights-inspired high-contrast dark athletic palette
val CalsBackground = Color(0xFF0D1115)
val CalsSurface = Color(0xFF151B22)
val CalsElevated = Color(0xFF1C242E)
val CalsBorder = Color(0xFF25303C)

val CalsForeground = Color(0xFFEEF3F7)
val CalsMuted = Color(0xFF94A3B4)

val CalsMint = Color(0xFF4BE3A5)
val CalsProtein = Color(0xFF4BE3A5)
val CalsCarbs = Color(0xFF5CC8FF)
val CalsFat = Color(0xFFFFB84D)
val CalsFiber = Color(0xFFC084FC)
val CalsDanger = Color(0xFFFF6B6B)
val CalsWarning = Color(0xFFFFB84D)

private val CalsDarkScheme = darkColorScheme(
    primary = CalsMint,
    onPrimary = Color(0xFF062317),
    primaryContainer = Color(0xFF123829),
    onPrimaryContainer = Color(0xFFB7F7DB),
    secondary = CalsCarbs,
    onSecondary = Color(0xFF052233),
    tertiary = CalsFat,
    background = CalsBackground,
    onBackground = CalsForeground,
    surface = CalsSurface,
    onSurface = CalsForeground,
    surfaceVariant = CalsElevated,
    onSurfaceVariant = CalsMuted,
    outline = CalsBorder,
    error = CalsDanger,
    onError = Color(0xFF2C0909),
)

private val CalsTypography = Typography(
    headlineLarge = TextStyle(
        fontSize = 30.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
    ),
    headlineSmall = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 23.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
)

@Composable
fun CalsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CalsDarkScheme,
        typography = CalsTypography,
        content = content,
    )
}

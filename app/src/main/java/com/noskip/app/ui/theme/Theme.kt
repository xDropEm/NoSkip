package com.noskip.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val NoSkipBackground = Color(0xFF0B0F14)
val NoSkipSurface = Color(0xFF141B24)
val NoSkipSurfaceVariant = Color(0xFF1D2733)
val NoSkipPrimary = Color(0xFF4FD1C5)
val NoSkipOnPrimary = Color(0xFF04201E)
val NoSkipSecondary = Color(0xFFF6AD55)
val NoSkipError = Color(0xFFFF6B6B)
val NoSkipTextPrimary = Color(0xFFF5F7FA)
val NoSkipTextSecondary = Color(0xFF9AA8B8)
val NoSkipSuccess = Color(0xFF68D391)

private val NoSkipColorScheme = darkColorScheme(
    primary = NoSkipPrimary,
    onPrimary = NoSkipOnPrimary,
    secondary = NoSkipSecondary,
    onSecondary = Color(0xFF241500),
    background = NoSkipBackground,
    onBackground = NoSkipTextPrimary,
    surface = NoSkipSurface,
    onSurface = NoSkipTextPrimary,
    surfaceVariant = NoSkipSurfaceVariant,
    onSurfaceVariant = NoSkipTextSecondary,
    error = NoSkipError,
    onError = Color(0xFF2A0505),
    outline = Color(0xFF334155)
)

private val NoSkipTypography = Typography(
    headlineLarge = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun NoSkipTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NoSkipColorScheme,
        typography = NoSkipTypography,
        content = content
    )
}

package com.jioenhance.mobile.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Obsidian = Color(0xFF0B0F12)
private val ObsidianRaised = Color(0xFF11181C)
private val Ghost = Color(0xFFE4ECEE)
private val Mist = Color(0xFFB6C4C8)
private val Cyan = Color(0xFF35E0D0)
private val CyanDeep = Color(0xFF00443E)
private val Emerald = Color(0xFF6DE3A4)
private val Ember = Color(0xFFFFB4A9)

private val DarkScheme = darkColorScheme(
    primary = Cyan,
    onPrimary = Color(0xFF00201C),
    primaryContainer = CyanDeep,
    onPrimaryContainer = Color(0xFF8DF7EA),
    secondary = Emerald,
    onSecondary = Color(0xFF003921),
    secondaryContainer = Color(0xFF13502F),
    onSecondaryContainer = Color(0xFF9CF7C2),
    tertiary = Color(0xFF9FD0FF),
    onTertiary = Color(0xFF00325A),
    tertiaryContainer = Color(0xFF1C4B74),
    onTertiaryContainer = Color(0xFFD1E4FF),
    error = Ember,
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Obsidian,
    onBackground = Ghost,
    surface = Obsidian,
    onSurface = Ghost,
    surfaceVariant = Color(0xFF1B2328),
    onSurfaceVariant = Mist,
    surfaceContainerLowest = Color(0xFF070A0C),
    surfaceContainerLow = Color(0xFF0E1417),
    surfaceContainer = ObsidianRaised,
    surfaceContainerHigh = Color(0xFF161F24),
    surfaceContainerHighest = Color(0xFF1C262C),
    outline = Color(0xFF3B484D),
    outlineVariant = Color(0xFF263136)
)

private val AppTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.6).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 27.sp,
        lineHeight = 33.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 23.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp
    )
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun JioEnhanceTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = DarkScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}

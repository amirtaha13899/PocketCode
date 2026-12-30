package com.pocketcode.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class BrandPalette(
    val codeBg: Color,
    val codeHeader: Color,
    val codeFg: Color,
    val codeMuted: Color,
    val inlineCodeBg: Color,
    val inlineCodeFg: Color,
    val diffAddBg: Color,
    val diffAddFg: Color,
    val diffDelBg: Color,
    val diffDelFg: Color,
    val userBubble: Color,
    val onUserBubble: Color,
    val logoStart: Color,
    val logoEnd: Color,
    val accentAmber: Color,
    val onAccentAmber: Color,
    val toolCard: Color,
)

private val LightPalette = BrandPalette(
    codeBg = Color(0xFF14161F),
    codeHeader = Color(0xFF1E2130),
    codeFg = Color(0xFFE8E8F2),
    codeMuted = Color(0xFF9AA0B4),
    inlineCodeBg = Color(0xFFE9E7F7),
    inlineCodeFg = Color(0xFF4A3FD0),
    diffAddBg = Color(0xFFDDF5E6),
    diffAddFg = Color(0xFF0E5A32),
    diffDelBg = Color(0xFFFBE0E1),
    diffDelFg = Color(0xFF8A1F27),
    userBubble = Color(0xFF5B4BDB),
    onUserBubble = Color(0xFFFFFFFF),
    logoStart = Color(0xFF6C5CE7),
    logoEnd = Color(0xFF00B8A0),
    accentAmber = Color(0xFFFFE7BF),
    onAccentAmber = Color(0xFF4A2E00),
    toolCard = Color(0xFFF2F1FA),
)

private val DarkPalette = BrandPalette(
    codeBg = Color(0xFF0A0C12),
    codeHeader = Color(0xFF161A26),
    codeFg = Color(0xFFE8E8F2),
    codeMuted = Color(0xFF8C93AA),
    inlineCodeBg = Color(0xFF2A2C48),
    inlineCodeFg = Color(0xFFBDB4FF),
    diffAddBg = Color(0xFF123A26),
    diffAddFg = Color(0xFF9BE7BB),
    diffDelBg = Color(0xFF45202A),
    diffDelFg = Color(0xFFFFB3B8),
    userBubble = Color(0xFF6C5CE7),
    onUserBubble = Color(0xFFFFFFFF),
    logoStart = Color(0xFF8B7BFF),
    logoEnd = Color(0xFF2FD6BE),
    accentAmber = Color(0xFF4A3818),
    onAccentAmber = Color(0xFFFFDFA8),
    toolCard = Color(0xFF1A1E2B),
)

val LocalBrand = staticCompositionLocalOf { LightPalette }

private val LightColors = lightColorScheme(
    primary = Color(0xFF5B4BDB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE5E0FF),
    onPrimaryContainer = Color(0xFF191450),
    secondary = Color(0xFF00897B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC6F3EB),
    onSecondaryContainer = Color(0xFF00332C),
    tertiary = Color(0xFF9A5B00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE2B8),
    onTertiaryContainer = Color(0xFF3A2200),
    background = Color(0xFFF7F7FB),
    onBackground = Color(0xFF14141C),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14141C),
    surfaceVariant = Color(0xFFEDECF5),
    onSurfaceVariant = Color(0xFF4A4A5C),
    outline = Color(0xFFC7C4DA),
    outlineVariant = Color(0xFFDDDBEA),
    error = Color(0xFFC63D48),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD9),
    onErrorContainer = Color(0xFF410008),
    surfaceContainer = Color(0xFFF0EFF7),
    surfaceContainerLow = Color(0xFFF5F4FA),
    surfaceContainerHigh = Color(0xFFEAE9F3),
    surfaceContainerHighest = Color(0xFFE4E2EE),
    surfaceContainerLowest = Color(0xFFFFFFFF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA99DFF),
    onPrimary = Color(0xFF1B1550),
    primaryContainer = Color(0xFF3A3090),
    onPrimaryContainer = Color(0xFFE5E0FF),
    secondary = Color(0xFF3DDBC4),
    onSecondary = Color(0xFF00332C),
    secondaryContainer = Color(0xFF005046),
    onSecondaryContainer = Color(0xFFC6F3EB),
    tertiary = Color(0xFFFFC46B),
    onTertiary = Color(0xFF3A2200),
    tertiaryContainer = Color(0xFF5A3D12),
    onTertiaryContainer = Color(0xFFFFE2B8),
    background = Color(0xFF0E1015),
    onBackground = Color(0xFFECEBF2),
    surface = Color(0xFF161923),
    onSurface = Color(0xFFECEBF2),
    surfaceVariant = Color(0xFF1E2230),
    onSurfaceVariant = Color(0xFFB9BCCD),
    outline = Color(0xFF3A3F52),
    outlineVariant = Color(0xFF2A2E3D),
    error = Color(0xFFFF7A85),
    onError = Color(0xFF3B0710),
    errorContainer = Color(0xFF4A1219),
    onErrorContainer = Color(0xFFFFDAD9),
    surfaceContainer = Color(0xFF141722),
    surfaceContainerLow = Color(0xFF11141D),
    surfaceContainerHigh = Color(0xFF1C2030),
    surfaceContainerHighest = Color(0xFF242838),
    surfaceContainerLowest = Color(0xFF0A0C12),
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 25.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp),
)

@Composable
fun PocketCodeTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val palette = if (darkTheme) DarkPalette else LightPalette
    CompositionLocalProvider(LocalBrand provides palette) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = AppTypography,
            content = content,
        )
    }
}

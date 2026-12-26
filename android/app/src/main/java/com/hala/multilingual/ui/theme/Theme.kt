package com.hala.multilingual.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Bảng màu xanh dương – trắng – cyan neon của HALA AI. */
object HalaColors {
    val BgDeep = Color(0xFF06123A)
    val BgMid = Color(0xFF0A2A7A)
    val BgDark = Color(0xFF040B26)
    val Blue = Color(0xFF2F6BFF)
    val BlueDeep = Color(0xFF2457E6)
    val BlueTeal = Color(0xFF0B86C9)
    val Cyan = Color(0xFF35E8FF)
    val TextDim = Color(0xFFB7C6F5)
    val Yellow = Color(0xFFFFD84A)
    val Good = Color(0xFF3DE08A)
    val Warn = Color(0xFFFFB547)
    val Bad = Color(0xFFFF5A7A)
    val Glass = Color(0x1AFFFFFF)
    val GlassStrong = Color(0x33FFFFFF)
    val Panel = Color(0xFF0B1E55)
}

private val HalaDark = darkColorScheme(
    primary = HalaColors.Cyan,
    onPrimary = Color(0xFF00212B),
    primaryContainer = HalaColors.BlueDeep,
    onPrimaryContainer = Color.White,
    secondary = HalaColors.Blue,
    onSecondary = Color.White,
    tertiary = HalaColors.Yellow,
    onTertiary = Color(0xFF2B2200),
    background = HalaColors.BgDeep,
    onBackground = Color.White,
    surface = HalaColors.Panel,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF12307F),
    onSurfaceVariant = HalaColors.TextDim,
    outline = Color(0x6635E8FF),
    error = HalaColors.Bad,
    onError = Color.White,
)

private val HalaTypography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

private val HalaShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Giao diện luôn tối (nền xanh navy + cyan neon) để hiệu ứng 3D/neon nổi bật. */
@Composable
fun HalaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = HalaDark, typography = HalaTypography, shapes = HalaShapes, content = content)
}

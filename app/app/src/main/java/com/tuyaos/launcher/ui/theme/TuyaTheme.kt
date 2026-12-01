package com.tuyaos.launcher.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class TuyaPalette(
    val isDark: Boolean,
    val paperBg: Color,
    val surfaceBar: Color,
    val surfaceCard: Color,
    val surfaceElevated: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkBorder: Color,
    val accentCobalt: Color,
    val accentCoral: Color,
    val accentMustard: Color,
    val accentMint: Color,
    val divider: Color
)

val LightTuyaPalette = TuyaPalette(
    isDark = false,
    paperBg = Color(0xFFF5F2EB),
    surfaceBar = Color(0xE8F7F4EE),
    surfaceCard = Color(0xF5FBF9F4),
    surfaceElevated = Color(0xFFFFFFFF),
    inkPrimary = Color(0xFF1E2126),
    inkSecondary = Color(0xFF5D646E),
    inkBorder = Color(0xFF282C33),
    accentCobalt = Color(0xFF3B74A8),
    accentCoral = Color(0xFFD96B4B),
    accentMustard = Color(0xFFD8A534),
    accentMint = Color(0xFF349074),
    divider = Color(0x2A1E2126)
)

val DarkTuyaPalette = TuyaPalette(
    isDark = true,
    paperBg = Color(0xFF22262C),
    surfaceBar = Color(0xE4292E36),
    surfaceCard = Color(0xF42D323B),
    surfaceElevated = Color(0xFF363C47),
    inkPrimary = Color(0xFFF2EFE8),
    inkSecondary = Color(0xFFA9B0BA),
    inkBorder = Color(0xFFDAD5CA),
    accentCobalt = Color(0xFF6BA6DC),
    accentCoral = Color(0xFFE68364),
    accentMustard = Color(0xFFE8BE5A),
    accentMint = Color(0xFF56B89A),
    divider = Color(0x2AF2EFE8)
)

val LocalTuyaPalette = staticCompositionLocalOf { LightTuyaPalette }

@Composable
fun TuyaTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) DarkTuyaPalette else LightTuyaPalette
    CompositionLocalProvider(LocalTuyaPalette provides palette) {
        content()
    }
}

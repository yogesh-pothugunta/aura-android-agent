package com.aura.agent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object AuraColors {
    val ObsidianBase = Color(0xFF040B09)
    val DeepVelvet = Color(0xFF07130F)
    val GlassSurface = Color(0x990C1C17)
    val GlassSurfaceStrong = Color(0xD6081511)
    val GoldRim = Color(0x47E8C67D)
    val GoldRimBright = Color(0x99E8C67D)
    val ChampagneGold = Color(0xFFE8C67D)
    val JadePrimary = Color(0xFF10B981)
    val JadeBright = Color(0xFF34D399)
    val JadeSoft = Color(0xFF6EE7B7)
    val JadeDeep = Color(0xFF065F46)
    val TextPrimary = Color(0xFFECFDF5)
    val TextMuted = Color(0x99ECFDF5)
    val AmberHold = Color(0xFFF59E0B)
    val DangerRose = Color(0xFFFB7185)
}

private val AuraColorScheme = darkColorScheme(
    primary = AuraColors.JadePrimary,
    onPrimary = Color(0xFF03120D),
    secondary = AuraColors.ChampagneGold,
    onSecondary = Color(0xFF1C1404),
    background = AuraColors.ObsidianBase,
    onBackground = AuraColors.TextPrimary,
    surface = AuraColors.DeepVelvet,
    onSurface = AuraColors.TextPrimary,
    error = AuraColors.DangerRose
)

private val AuraTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.6.sp
    )
)

@Composable
fun AuraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AuraColorScheme,
        typography = AuraTypography,
        content = content
    )
}

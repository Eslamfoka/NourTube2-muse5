package com.nourtube.desktop

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * NourTube's brand palette, matched to the Android app: a near-black ground with the warm
 * ember → gold "filament" accents ("NOUR" = light) and the signature red. Kept in one place so every
 * screen reads as the same app as the phone.
 */
object NourColors {
    val BgTop = Color(0xFF0B0B10)
    val BgBottom = Color(0xFF050507)
    val Surface = Color(0xFF16161C)
    val SurfaceVariant = Color(0xFF23232C)
    val Bar = Color(0xFF121216)
    val Red = Color(0xFFE53935)
    val Ember = Color(0xFFFF7A45)
    val Gold = Color(0xFFFFC46B)
    val TextPrimary = Color.White
    val TextDim = Color(0xFFAFAFBA)

    /** The gold → ember → red wordmark gradient used for the NourTube brand. */
    val brandBrush: Brush = Brush.horizontalGradient(listOf(Gold, Ember, Red))
}

val NourColorScheme = darkColorScheme(
    primary = NourColors.Red,
    onPrimary = Color.White,
    secondary = NourColors.Ember,
    onSecondary = Color.Black,
    tertiary = NourColors.Gold,
    onTertiary = Color.Black,
    background = NourColors.BgTop,
    onBackground = NourColors.TextPrimary,
    surface = NourColors.Surface,
    onSurface = NourColors.TextPrimary,
    surfaceVariant = NourColors.SurfaceVariant,
    onSurfaceVariant = NourColors.TextDim,
    error = NourColors.Red,
    onError = Color.White,
)

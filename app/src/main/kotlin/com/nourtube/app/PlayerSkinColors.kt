package com.nourtube.app

import androidx.compose.ui.graphics.Color

/** The accent colour a [PlayerSkin] paints the player controls (seek bar, buttons, highlights). */
fun accent(skin: PlayerSkin): Color = when (skin) {
    PlayerSkin.CLASSIC -> Color(0xFFE53935) // NourTube red
    PlayerSkin.NEON -> Color(0xFF00E5FF)    // cyan
    PlayerSkin.GLASS -> Color(0xFFFFFFFF)   // white on frosted scrim
    PlayerSkin.SUNSET -> Color(0xFFFF8A3D)  // warm ember
    PlayerSkin.MUSIC -> Color(0xFFFFB74D)   // amber — the music-player waveform look
}

/** The scrim/background colour behind the controls for this skin. */
fun scrim(skin: PlayerSkin): Color = when (skin) {
    PlayerSkin.CLASSIC -> Color.Black.copy(alpha = 0.45f)
    PlayerSkin.NEON -> Color(0xFF0A0A18).copy(alpha = 0.55f)
    PlayerSkin.GLASS -> Color.White.copy(alpha = 0.12f)
    PlayerSkin.SUNSET -> Color(0xFF241014).copy(alpha = 0.55f)
    PlayerSkin.MUSIC -> Color(0xFF1A1207).copy(alpha = 0.6f)
}

package com.nourtube.app.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage

/**
 * The picture inside a division tile's medallion (Round 32): a real image wherever one exists,
 * the drawn vector icon only as a last resort. Order: brand logo (OSN, MBC, ...), country flag,
 * a representative poster from the category's own content (movies / series), then the icon.
 * An image that fails to load falls back to the icon, so a tile is never blank.
 */
@Composable
internal fun TileMedallionContent(
    visual: CategoryVisual,
    logoUrl: String?,
    flag: String?,
    posterUrl: String?,
    iconSize: Int = 24,
    yearLabel: String? = null,
    grayscale: Boolean = false,
) {
    @Composable
    fun fallbackIcon() = Icon(visual.icon, null, tint = visual.tint, modifier = Modifier.size(iconSize.dp))
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
    when {
        logoUrl != null -> Box(
            Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.92f)).padding(4.dp),
            contentAlignment = Alignment.Center,
        ) {
            SubcomposeAsyncImage(
                model = logoUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                loading = { Box(Modifier.fillMaxSize()) },
                error = { fallbackIcon() },
            )
        }
        flag != null -> Text(flag, fontSize = 60.sp)
        posterUrl != null -> SubcomposeAsyncImage(
            model = posterUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            colorFilter = if (grayscale) androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0f) },
            ) else null,
            modifier = Modifier.fillMaxSize(),
            loading = { Box(Modifier.fillMaxSize()) },
            error = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { fallbackIcon() } },
        )
        else -> fallbackIcon()
    }
    if (yearLabel != null) {
        // The year, so 2024 / 2025 / 2026 groups can be told apart at a glance.
        Text(
            text = yearLabel,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.62f))
                .padding(vertical = 1.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
    }
}

private val YEAR_RE = Regex("(?<![0-9])(20[0-9]{2})(?![0-9])")
private val QUALITY_RE = Regex("(?i)(?<![a-z0-9])(cam|hdcam|hevc\\+?|h\\.?265|2160p|1080p|720p|480p|4k|uhd|fhd)(?![a-z0-9])")

/**
 * The small label drawn on a division picture: the quality (CAM, HEVC, 720P, 4K ...) when the group
 * name carries one, with the two-digit year, so "ARABIC MOVIES 2024/2025" and "... CAM/720P" groups
 * are told apart at a glance. Null when the name has neither. Pure and unit-tested.
 */
fun tileBadgeText(title: String): String? {
    val year = YEAR_RE.find(title)?.value?.takeLast(2)
    val quality = QUALITY_RE.find(title)?.value?.uppercase()?.replace(".", "")
    return listOfNotNull(year, quality).joinToString(" ").ifBlank { null }
}

/** Classic / black-and-white groups show their poster in black and white. */
fun isClassicGroup(title: String): Boolean {
    val t = title.lowercase()
    return "classic" in t || "black" in t || "\u0643\u0644\u0627\u0633\u064A\u0643" in t || "\u0642\u062F\u064A\u0645" in t
}

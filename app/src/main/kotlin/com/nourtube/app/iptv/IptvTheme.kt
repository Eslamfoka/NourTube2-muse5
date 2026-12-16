package com.nourtube.app.iptv

import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * The IPTV section's Nova-style "red edition" visual language (redesign T1). One palette + a handful
 * of shared building blocks, so no leaf screen ever hardcodes a color — the whole IPTV redesign
 * (spec: docs/superpowers/specs/2026-07-17-iptv-nova-redesign-design.md §2) derives from here.
 */
object IptvPalette {
    /** NourTube2: true when the app is in Light theme. Snapshot state, so readers recompose on a switch. */
    var light by androidx.compose.runtime.mutableStateOf(false)

    val AccentRed = Color(0xFFE50914)
    val AccentDeep = Color(0xFFB00610)
    /** Warm gold sibling accent (Round 12 polish): ratings, watched-progress, feature highlights. */
    val AccentGold: Color get() = if (light) Color(0xFF9A6700) else Color(0xFFFFC107)
    // Round 14 "Into the Theatre": true OLED near-blacks. NourTube2: light variants for Light theme.
    val BgTop: Color get() = if (light) Color(0xFFF7F5F3) else Color(0xFF050507)
    val BgMid: Color get() = if (light) Color(0xFFF1EEEB) else Color(0xFF0B0B10)
    val BgBottom: Color get() = if (light) Color(0xFFEBE7E3) else Color(0xFF000000)
    val SidebarBlack: Color get() = if (light) Color(0xFFEFEBE7) else Color(0xFF000000)
    val CardWhite: Color get() = if (light) Color.Black.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.10f)
    /** Hairline stroke that gives frosted surfaces their glass edge (Round 12 polish). */
    val CardStroke: Color get() = if (light) Color.Black.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.14f)
    val TextPrimary: Color get() = if (light) Color(0xFF15151B) else Color.White
    val TextSecondary: Color get() = if (light) Color(0xFF15151B).copy(alpha = 0.68f) else Color.White.copy(alpha = 0.7f)
}

/**
 * Full-screen theatre backdrop every IPTV screen sits on (Round 14 "Into the Theatre"): a true
 * OLED near-black room, a red PROJECTOR BEAM radiating from top-center, and a bottom vignette
 * that sinks the floor into darkness — the light lives around the content, like a cinema hall.
 * Still cheap: three static brushes, no blur, no animation.
 */
@Composable
fun IptvGradientBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(IptvPalette.BgTop, IptvPalette.BgMid, IptvPalette.BgBottom)),
            )
            .background(
                Brush.radialGradient(
                    colors = listOf(IptvPalette.AccentRed.copy(alpha = if (IptvPalette.light) 0.08f else 0.20f), Color.Transparent),
                    center = Offset(x = 540f, y = 0f),
                    radius = 1200f,
                ),
            )
            .background(
                Brush.verticalGradient(
                    0.70f to Color.Transparent,
                    1.0f to Color.Black.copy(alpha = if (IptvPalette.light) 0f else 0.55f),
                ),
            ),
        content = content,
    )
}

/**
 * Tactile press feedback (Round 14): the element sinks slightly while pressed, like a physical
 * cinema button. One float animation, only while interacting — costs nothing at rest.
 */
@Composable
fun Modifier.pressScale(interactionSource: MutableInteractionSource): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "pressScale",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Cinema marquee section header (Round 14): centered uppercase gold lettering between thin gold
 * light-rules — the "NOW SHOWING" sign language used for section titles across the IPTV screens.
 */
@Composable
fun IptvMarqueeHeader(text: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, IptvPalette.AccentGold.copy(alpha = 0.6f)),
                    ),
                ),
        )
        Text(
            text = text.uppercase(),
            color = IptvPalette.AccentGold,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            letterSpacing = 3.sp,
            // One line, centred in a bounded slot: long portal/sample names ellipsize instead of
            // wrapping into a cramped two-line header (emulator report, Dec 3 2026).
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(4f, fill = false).padding(horizontal = 12.dp),
        )
        Box(
            Modifier
                .weight(1f)
                .height(1.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(IptvPalette.AccentGold.copy(alpha = 0.6f), Color.Transparent),
                    ),
                ),
        )
    }
}

/** The NourTube brand mark (red N tile + wordmark) — stands where Nova's logo stood in the reference UI. */
@Composable
fun NourTubeLogo(modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Brush.linearGradient(listOf(IptvPalette.AccentRed, IptvPalette.AccentDeep))),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "N",
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = "NourTube",
            color = IptvPalette.TextPrimary,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * Nova's translucent "frosted" rounded card/pill, optionally clickable. Round 12 polish: a
 * hairline glass stroke + a faint top-lit vertical sheen so cards read as layered glass.
 */
@Composable
fun IptvFrostedCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    // Round 14: clickable cards sink slightly while pressed (cinema-button feel) — the press
    // scale wraps the whole card, and the same interaction source still drives the ripple.
    val pressModifier = if (onClick != null) {
        val interactionSource = remember { MutableInteractionSource() }
        Modifier
            .pressScale(interactionSource)
            .clip(shape)
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current, onClick = onClick)
    } else {
        Modifier.clip(shape)
    }
    Box(
        modifier = modifier
            .then(pressModifier)
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.14f), IptvPalette.CardWhite),
                ),
            )
            .border(1.dp, IptvPalette.CardStroke, shape),
        content = content,
    )
}

/** Primary action button: red gradient pill with white text (Nova's "Play - S1:E1" treatment). */
@Composable
fun IptvPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.horizontalGradient(listOf(IptvPalette.AccentRed, IptvPalette.AccentDeep)))
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = IptvPalette.TextPrimary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** Five-star rating row: filled count = rating rounded, red on dim (Nova's detail/episode stars). */
@Composable
fun IptvStarRating(rating5: Float?, modifier: Modifier = Modifier) {
    val filled = rating5?.roundToInt()?.coerceIn(0, 5) ?: 0
    Row(modifier = modifier) {
        repeat(5) { index ->
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                // Round 12 polish: gold stars read as "rating" instantly (red stayed too busy
                // against the crimson backdrop).
                tint = if (index < filled) IptvPalette.AccentGold else IptvPalette.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

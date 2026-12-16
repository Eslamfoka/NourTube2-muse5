package com.nourtube.app.core.ui.components

import com.nourtube.app.core.model.readableUploadText
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nourtube.app.core.model.Video
import java.util.Locale
import androidx.compose.ui.res.stringResource
import com.nourtube.app.core.ui.R

/**
 * Applies [VideoCard]'s tap (open video) and long-press (open options sheet) gestures.
 *
 * [ExperimentalFoundationApi] is required by [combinedClickable] itself; it is opted into here,
 * on this small private helper, rather than on [VideoCard] as a whole, so the opt-in doesn't leak
 * across the rest of the composable's body (repo review precedent flagged over-broad `@OptIn`).
 */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.videoCardGestures(onClick: () -> Unit, onLongClick: () -> Unit): Modifier =
    combinedClickable(onClick = onClick, onLongClick = onLongClick)

/**
 * GreenTuber-style large video card: a full-width 16:9 thumbnail with a duration badge, followed
 * by a metadata row (channel avatar, title + subtitle, 3-dot options button).
 *
 * Tapping the card invokes [onClick]; long-pressing it invokes [onLongPress] (opens the options
 * sheet). The 3-dot button invokes [onOptionsClick], which callers wire to the same options-sheet
 * action as [onLongPress] -- both are exposed separately here because they're triggered by
 * different gestures, not because they're expected to do different things.
 */
@Composable
fun VideoCard(
    video: Video,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onOptionsClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: FeedBadge = FeedBadge.None,
    watchedFraction: Float = 0f,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .videoCardGestures(onClick = onClick, onLongClick = onLongPress),
    ) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            // `AsyncImage` already renders nothing for a blank/invalid `thumbnailUrl` (the
            // defensive fallback value for a video with no usable thumbnail).
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Text(
                text = formatVideoDuration(video.durationSeconds),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            // v1.11.8: NEW / UNWATCHED badge, top-left so it never collides with the duration.
            if (badge != FeedBadge.None) {
                Text(
                    text = badge.label,
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .background(badge.color, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            // Resume progress, reusing WatchProgressStore. Deliberately separate from the watched
            // badge: a part-watched video can be both partly-progressed and still unwatched.
            if (watchedFraction > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(watchedFraction.coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(Color(0xFFE53935)),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // Per Task 1's review correction, `channelAvatarUrl` is `""` (never null) when
            // absent, so `isNullOrBlank()` -- not a null check -- is what actually hides it.
            if (!video.channelAvatarUrl.isNullOrBlank()) {
                AsyncImage(
                    model = video.channelAvatarUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape),
                )
                Spacer(modifier = Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                )
                Text(
                    text = videoCardSubtitle(video),
                    style = MaterialTheme.typography.bodySmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onOptionsClick) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cui_video_options))
            }
        }
    }
}

/**
 * Builds the "channelName • {views} views • uploadedText" subtitle line, omitting whichever
 * parts are `null` (view count and upload text are both optional -- "unknown", not "zero"/"").
 *
 * `@Composable` because "views" is a translated string resource now, not an English suffix.
 */
@Composable
private fun videoCardSubtitle(video: Video): String {
    val parts = mutableListOf(video.channelName)
    video.viewCount?.let { parts += stringResource(R.string.cui_views, formatViewCount(it)) }
    readableUploadText(video.uploadedText)?.let { parts += it }
    // Item 2 (NourTube2): isolate each part so an Arabic channel name next to "48K views" cannot
    // reorder the digits and letters of its neighbours (bidi isolates FSI ... PDI).
    return parts.joinToString(" \u2022 ") { "\u2068$it\u2069" }
}

/**
 * Formats [count] as a short, human-readable view-count label for [VideoCard]'s subtitle, e.g.
 * "51K views" or "3.4M views".
 *
 * Boundaries (YouTube-style abbreviations):
 * - `< 1_000`: the raw number, e.g. `999` -> "999".
 * - `< 1_000_000`: whole thousands via integer division (no decimal), e.g. `51_234` -> "51K".
 * - `< 1_000_000_000`: millions with one decimal place, trailing ".0" trimmed,
 *   e.g. `3_400_000` -> "3.4M", `12_000_000` -> "12M".
 * - `>= 1_000_000_000`: billions, same one-decimal-trimmed rule, e.g. `1_500_000_000` -> "1.5B".
 *
 * Promotion rule: the millions branch rounds to one decimal place, so a value that *rounds up* to
 * 1000 or more of the current unit is promoted to the next unit instead of being rendered
 * out-of-range -- e.g. `999_999_999` rounds to "1000.0" million, so it's rendered as "1B" rather
 * than "1000M". (The thousands branch above uses integer division/truncation, not rounding, so it
 * can never overflow into "1000K" the same way; no equivalent promotion is needed there.)
 *
 * All formatting uses [Locale.ROOT] so the decimal separator is always "." regardless of the
 * JVM's default locale (some locales render decimals with "," instead).
 *
 * Negative values are clamped to zero (defensive; NewPipeExtractor should never report a negative
 * view count, but nothing upstream of this formatter guards against it).
 */
fun formatViewCount(count: Long): String {
    val clamped = count.coerceAtLeast(0L)
    return when {
        clamped < 1_000L -> clamped.toString()
        clamped < 1_000_000L -> "${clamped / 1_000L}K"
        clamped < 1_000_000_000L -> formatMillionsOrPromoteToBillions(clamped)
        else -> "${trimTrailingPointZero(clamped / 1_000_000_000.0)}B"
    }
}

/**
 * Formats [clamped] (always `< 1_000_000_000`) as millions, unless rounding to one decimal place
 * pushes it up to 1000 or more of that unit, in which case it's promoted to billions instead --
 * see the promotion rule in [formatViewCount]'s KDoc.
 */
private fun formatMillionsOrPromoteToBillions(clamped: Long): String {
    val roundedMillions = "%.1f".format(Locale.ROOT, clamped / 1_000_000.0)
    return if (roundedMillions.toDouble() >= 1000.0) {
        "${trimTrailingPointZero(clamped / 1_000_000_000.0)}B"
    } else {
        "${roundedMillions.removeSuffix(".0")}M"
    }
}

private fun trimTrailingPointZero(value: Double): String =
    "%.1f".format(Locale.ROOT, value).removeSuffix(".0")

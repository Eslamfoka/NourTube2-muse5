package com.nourtube.app.iptv

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/**
 * Where the Live TV section's **app-owned** text becomes a translated string, and — just as
 * important — where the text that is *not* ours is left alone.
 *
 * The Live TV UI mixes two kinds of label on the same list:
 *
 * - **Ours.** The five special sidebar buckets (ALL / FAVOURITES / CHANNELS HISTORY /
 *   CONTINUE WATCHING / RECENTLY ADDED), the freshness line under each home card, the catch-up
 *   time presets. These are written by this app and must follow the app's language setting.
 * - **The portal's.** Every other sidebar row is a category the IPTV provider sent us —
 *   "English Movies 2026", "Arabic Movies 2026", a channel name, a film title. Those are content,
 *   not UI: translating them would be inventing data the provider never sent, and would break the
 *   name-matching that [categoryVisual] and the search box do. They are rendered verbatim.
 *
 * [iptvSidebarRowLabelRes] is the seam between the two: a resource id for a bucket we own, `null`
 * for anything that came off the wire. Callers render `labelRes?.let { stringResource(it) } ?: name`.
 *
 * Split out of `IptvBuckets.kt` for the same reason `KidsCategoryLabels.kt` is split out of
 * `KidsChannels.kt`: that file is pure bucketing logic with its own unit tests and no `R`
 * reference, and it stays that way.
 */
@StringRes
fun iptvSidebarRowLabelRes(rowId: String): Int? = when (rowId) {
    SPECIAL_ALL -> R.string.iptv_bucket_all
    SPECIAL_FAVOURITES -> R.string.iptv_bucket_favourites
    SPECIAL_HISTORY -> R.string.iptv_bucket_channels_history
    SPECIAL_CONTINUE -> R.string.iptv_bucket_continue_watching
    SPECIAL_RECENT -> R.string.iptv_bucket_recently_added
    else -> null
}

/**
 * The label to draw for [row]: the translated bucket name when the row is one of ours, the
 * portal's own category name otherwise (never translated — see this file's doc).
 */
@Composable
fun iptvSidebarRowLabel(row: IptvSidebarRow): String =
    iptvSidebarRowLabelRes(row.id)?.let { stringResource(it) } ?: row.name

/**
 * The home cards' "Last updated: …" value, translated. The pure [formatAgo] still exists and is
 * still unit-tested — it is the English wording and the desktop's — but nothing in the phone UI
 * calls it any more.
 */
@Composable
fun iptvFreshnessLabel(thenMs: Long?, nowMs: Long): String {
    if (thenMs == null) return stringResource(R.string.iptv_ago_never)
    val minutes = (nowMs - thenMs) / 60_000
    return when {
        minutes < 1 -> stringResource(R.string.iptv_ago_just_now)
        minutes < 60 -> stringResource(R.string.iptv_ago_minutes, minutes.toInt())
        minutes < 24 * 60 -> stringResource(R.string.iptv_ago_hours, (minutes / 60).toInt())
        minutes < 48 * 60 -> stringResource(R.string.iptv_ago_one_day)
        else -> stringResource(R.string.iptv_ago_days, (minutes / (24 * 60)).toInt())
    }
}

/** The translated label for a catch-up preset ([CatchupPreset.offsetMinutes] identifies it). */
@StringRes
fun catchupPresetLabelRes(offsetMinutes: Int): Int = when (offsetMinutes) {
    30 -> R.string.iptv_catchup_30_min
    60 -> R.string.iptv_catchup_1_hour
    3 * 60 -> R.string.iptv_catchup_3_hours
    6 * 60 -> R.string.iptv_catchup_6_hours
    else -> R.string.iptv_catchup_yesterday
}

/** The translated label for a play-queue entry's kind ("movie"/"series"/"live"/"catchup"). */
@StringRes
fun iptvQueueKindLabelRes(kind: String): Int = when (kind) {
    "movie" -> R.string.iptv_kind_movie
    "series" -> R.string.iptv_kind_series
    "live" -> R.string.iptv_kind_live_channel
    else -> R.string.iptv_kind_catchup
}

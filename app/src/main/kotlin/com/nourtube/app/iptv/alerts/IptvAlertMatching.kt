package com.nourtube.app.iptv.alerts

import com.nourtube.app.iptv.IptvEpgProgram
import com.nourtube.app.iptv.IptvMovie

/** How long before kick-off the "starting soon" alert fires. The owner asked for five minutes. */
const val MATCH_LEAD_SECONDS = 5 * 60L

/**
 * The worker's polling period. Alerts are matched against a window this wide so a match can't slip
 * between two runs and go unannounced.
 */
const val ALERT_POLL_MINUTES = 15L

/** A match that has already started is only worth announcing for this long. */
private const val JUST_STARTED_GRACE_SECONDS = 8 * 60L

/**
 * Separators that mean "team A against team B" in an EPG title, across the languages the owner's
 * portal actually uses. Matched case-insensitively, and only with surrounding whitespace so
 * "Chelsea" isn't split on its own "v", and Arabic "ضد" is caught alongside the Latin forms.
 */
private val VERSUS_SEPARATORS = listOf(" vs ", " vs. ", " v ", " x ", " ضد ", " و ")

/** What kind of alert an upcoming programme warrants. */
enum class MatchAlertKind {
    /** Kick-off is within [MATCH_LEAD_SECONDS]. */
    StartingSoon,

    /** It has just kicked off — the fallback when the app wasn't awake for the pre-match alert. */
    JustStarted,
}

/** A fixture found in the EPG, ready to notify about. */
data class MatchAlert(
    val channelStreamId: String,
    val channelName: String,
    val categoryId: String,
    /** As the EPG reports it, e.g. "Al Ahly vs Zamalek". */
    val title: String,
    val startUnixSeconds: Long,
    val kind: MatchAlertKind,
) {
    /**
     * Stable identity for de-duplication. Keyed on channel + start time rather than title, because
     * portals routinely re-word the same fixture between EPG refreshes ("Ahly vs Zamalek" one hour,
     * "Al Ahly - Zamalek" the next) and the owner should not be told twice.
     */
    val dedupeKey: String get() = "$channelStreamId@$startUnixSeconds@${kind.name}"
}

/**
 * Whether [title] reads like a fixture between two sides.
 *
 * Deliberately shallow: it looks for a "versus" separator with something on both sides, and doesn't
 * try to decide whether the something is a football team. A portal EPG has no sport/category field
 * to rely on, so the alternative would be a hardcoded list of club names that goes stale and misses
 * every match the owner actually cares about. The cost of the loose rule is the occasional non-match
 * alert on a channel the owner already watches; the cost of a strict one is silently missing the
 * Cairo derby. Pure.
 */
fun looksLikeMatchTitle(title: String): Boolean {
    val padded = " ${title.trim().lowercase()} "
    val separator = VERSUS_SEPARATORS.firstOrNull { padded.contains(it) } ?: return false
    val index = padded.indexOf(separator)
    val left = padded.take(index).trim()
    val right = padded.drop(index + separator.length).trim()
    // Both sides must name something; "vs" alone, or "Live vs" with nothing after, isn't a fixture.
    return left.length >= 2 && right.length >= 2
}

/**
 * Turns one channel's EPG into the alerts due right now.
 *
 * A programme qualifies when it looks like a fixture ([looksLikeMatchTitle]) and its kick-off is
 * either within the next [MATCH_LEAD_SECONDS] + one polling period (so a match can't fall between
 * two runs unannounced) or within the last [JUST_STARTED_GRACE_SECONDS]. The window is deliberately
 * wider than the lead time; the de-duplication in [IptvAlertStore] is what stops that turning into
 * repeat notifications. Pure.
 */
fun matchAlertsFor(
    channelStreamId: String,
    channelName: String,
    categoryId: String,
    programs: List<IptvEpgProgram>,
    nowUnixSeconds: Long,
    pollSeconds: Long = ALERT_POLL_MINUTES * 60,
): List<MatchAlert> = programs.mapNotNull { program ->
    val start = program.startUnixSeconds ?: return@mapNotNull null
    if (!looksLikeMatchTitle(program.title)) return@mapNotNull null
    val secondsUntilStart = start - nowUnixSeconds
    val kind = when {
        secondsUntilStart in 0..(MATCH_LEAD_SECONDS + pollSeconds) -> MatchAlertKind.StartingSoon
        secondsUntilStart < 0 && -secondsUntilStart <= JUST_STARTED_GRACE_SECONDS -> MatchAlertKind.JustStarted
        else -> return@mapNotNull null
    }
    MatchAlert(
        channelStreamId = channelStreamId,
        channelName = channelName,
        categoryId = categoryId,
        title = program.title.trim(),
        startUnixSeconds = start,
        kind = kind,
    )
}

/** A newly-added episode of a series the owner already watches. */
data class NewEpisodeAlert(
    val seriesId: String,
    val seriesName: String,
    val coverUrl: String,
    val newEpisodeCount: Int,
    val latestLabel: String,
)

/**
 * How many episodes a series gained since the last check, or null when it gained none.
 *
 * A **drop** in count is not an alert and not an error — portals prune old seasons, and treating
 * that as "-3 new episodes" would be nonsense. The caller stores the new count either way, so a
 * pruned series doesn't then report every re-added episode as new. Pure.
 */
fun newEpisodeCount(previousCount: Int, currentCount: Int): Int? {
    if (previousCount <= 0) return null // First sight of a series is a baseline, not news.
    val gained = currentCount - previousCount
    return if (gained > 0) gained else null
}

/**
 * Movies added to the portal since [sinceUnixSeconds], newest first, capped at [limit].
 *
 * Entries with no `added` timestamp are skipped rather than guessed at: a portal that reports 0 for
 * everything would otherwise announce its entire back catalogue on the first run. Pure.
 */
fun newMoviesSince(
    movies: List<IptvMovie>,
    sinceUnixSeconds: Long,
    limit: Int = 5,
): List<IptvMovie> {
    if (sinceUnixSeconds <= 0) return emptyList()
    return movies
        .filter { it.addedUnixSeconds > sinceUnixSeconds && !it.isAdult }
        .sortedByDescending { it.addedUnixSeconds }
        .take(limit)
}

/** The newest `added` timestamp in [movies], for the next run's baseline. 0 when none report one. */
fun newestAddedTimestamp(movies: List<IptvMovie>): Long =
    movies.maxOfOrNull { it.addedUnixSeconds } ?: 0L

/** "Al Ahly vs Zamalek starts in 5 minutes" / "…is starting now". */
fun matchAlertText(alert: MatchAlert, nowUnixSeconds: Long): String {
    val minutes = ((alert.startUnixSeconds - nowUnixSeconds) / 60).toInt()
    return when {
        alert.kind == MatchAlertKind.JustStarted -> "Started now on ${alert.channelName}"
        minutes <= 1 -> "Starting now on ${alert.channelName}"
        else -> "Starts in $minutes min on ${alert.channelName}"
    }
}

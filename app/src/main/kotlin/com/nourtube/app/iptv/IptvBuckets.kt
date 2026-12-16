package com.nourtube.app.iptv

/**
 * Pure sidebar-bucketing logic for the Nova-style category browser (redesign T5). The browse UI
 * shows a left sidebar of rows — special buckets (ALL / FAVOURITES / CHANNELS HISTORY or
 * CONTINUE WATCHING / RECENTLY ADDED) followed by the portal's own categories — each with an item
 * count, and a grid of whatever the selected row contains. Everything here is a client-side
 * projection of a section's already-fetched full catalog (see IptvCatalogRepository); no I/O.
 */

/**
 * One sidebar row. Special buckets use the SPECIAL_* ids; portal categories use their own id.
 *
 * **[name] is the portal's own category name for a portal row, and an English fallback for one of
 * ours.** The UI does not render [name] for our buckets: `IptvLabels.iptvSidebarRowLabel` maps a
 * SPECIAL_* id to a translated string resource and only falls through to [name] for a row that came
 * off the wire. That split is what keeps this file pure Kotlin — no `R` reference — which its own
 * unit tests and the ordering logic here depend on, and it is what stops a provider category like
 * "Arabic Movies 2026" from being "translated" into something the provider never sent.
 */
data class IptvSidebarRow(
    val id: String,
    val name: String,
    val count: Int,
    /** A representative poster from the category's own content (movies/series), for the tile picture. */
    val coverUrl: String? = null,
)

const val SPECIAL_ALL = "__all__"
const val SPECIAL_FAVOURITES = "__fav__"
const val SPECIAL_HISTORY = "__history__"
const val SPECIAL_CONTINUE = "__continue__"
const val SPECIAL_RECENT = "__recent__"

/** How many items RECENTLY ADDED shows at most. */
private const val RECENT_CAP = 100

fun liveSidebarRows(
    catalog: LiveCatalog,
    favorites: List<IptvChannel>,
    history: List<IptvChannel>,
): List<IptvSidebarRow> = buildList {
    add(IptvSidebarRow(SPECIAL_ALL, "ALL", catalog.channels.size))
    add(IptvSidebarRow(SPECIAL_FAVOURITES, "FAVOURITES", favorites.size))
    add(IptvSidebarRow(SPECIAL_HISTORY, "CHANNELS HISTORY", history.size))
    catalog.categories.forEach { category ->
        add(IptvSidebarRow(category.id, category.name, catalog.channels.count { it.categoryId == category.id }))
    }
}

fun channelsForRow(
    rowId: String,
    catalog: LiveCatalog,
    favorites: List<IptvChannel>,
    history: List<IptvChannel>,
): List<IptvChannel> = when (rowId) {
    SPECIAL_ALL -> catalog.channels
    SPECIAL_FAVOURITES -> favorites
    SPECIAL_HISTORY -> history
    else -> catalog.channels.filter { it.categoryId == rowId }
}

fun movieSidebarRows(
    catalog: MovieCatalog,
    favoriteMovieIds: Set<String>,
    continueIds: List<String>,
    hideAdult: Boolean,
): List<IptvSidebarRow> {
    val visible = catalog.movies.visibleMovies(hideAdult)
    val visibleIds = visible.mapTo(mutableSetOf()) { it.streamId }
    return buildList {
        add(IptvSidebarRow(SPECIAL_ALL, "ALL", visible.size))
        add(IptvSidebarRow(SPECIAL_FAVOURITES, "FAVOURITES", visible.count { it.streamId in favoriteMovieIds }))
        add(IptvSidebarRow(SPECIAL_CONTINUE, "CONTINUE WATCHING", continueIds.count { it in visibleIds }))
        add(IptvSidebarRow(SPECIAL_RECENT, "RECENTLY ADDED", recentlyAddedMovies(visible).size, recentlyAddedMovies(visible).firstOrNull { !it.iconUrl.isNullOrBlank() }?.iconUrl))
        val byCategory = visible.groupBy { it.categoryId }
        catalog.categories.forEach { category ->
            val items = byCategory[category.id].orEmpty()
            add(IptvSidebarRow(category.id, category.name, items.size, items.filter { !it.iconUrl.isNullOrBlank() }.maxByOrNull { it.addedUnixSeconds }?.iconUrl))
        }
    }
}

fun moviesForRow(
    rowId: String,
    catalog: MovieCatalog,
    favoriteMovieIds: Set<String>,
    continueIds: List<String>,
    hideAdult: Boolean,
): List<IptvMovie> {
    val visible = catalog.movies.visibleMovies(hideAdult)
    return when (rowId) {
        SPECIAL_ALL -> visible
        SPECIAL_FAVOURITES -> visible.filter { it.streamId in favoriteMovieIds }
        // Continue Watching keeps the position store's own most-recent-first order.
        SPECIAL_CONTINUE -> {
            val byId = visible.associateBy { it.streamId }
            continueIds.mapNotNull { byId[it] }
        }
        SPECIAL_RECENT -> recentlyAddedMovies(visible)
        else -> visible.filter { it.categoryId == rowId }
    }
}

/** Newest first by the portal's `added` timestamp, capped — the movie RECENTLY ADDED bucket. */
fun recentlyAddedMovies(movies: List<IptvMovie>): List<IptvMovie> =
    movies.sortedByDescending { it.addedUnixSeconds }.take(RECENT_CAP)

fun seriesSidebarRows(
    catalog: SeriesCatalog,
    favoriteSeriesIds: Set<String>,
    continueIds: List<String>,
): List<IptvSidebarRow> {
    val all = catalog.series
    val allIds = all.mapTo(mutableSetOf()) { it.seriesId }
    return buildList {
        add(IptvSidebarRow(SPECIAL_ALL, "ALL", all.size))
        add(IptvSidebarRow(SPECIAL_FAVOURITES, "FAVOURITES", all.count { it.seriesId in favoriteSeriesIds }))
        add(IptvSidebarRow(SPECIAL_CONTINUE, "CONTINUE WATCHING", continueIds.count { it in allIds }))
        add(IptvSidebarRow(SPECIAL_RECENT, "RECENTLY ADDED", recentlyAddedSeries(all).size, recentlyAddedSeries(all).firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl))
        val byCategory = all.groupBy { it.categoryId }
        catalog.categories.forEach { category ->
            val items = byCategory[category.id].orEmpty()
            add(IptvSidebarRow(category.id, category.name, items.size, items.filter { !it.coverUrl.isNullOrBlank() }.maxByOrNull { it.releaseDate.orEmpty() }?.coverUrl))
        }
    }
}

fun seriesForRow(
    rowId: String,
    catalog: SeriesCatalog,
    favoriteSeriesIds: Set<String>,
    continueIds: List<String>,
): List<IptvSeries> = when (rowId) {
    SPECIAL_ALL -> catalog.series
    SPECIAL_FAVOURITES -> catalog.series.filter { it.seriesId in favoriteSeriesIds }
    SPECIAL_CONTINUE -> {
        val byId = catalog.series.associateBy { it.seriesId }
        continueIds.mapNotNull { byId[it] }
    }
    SPECIAL_RECENT -> recentlyAddedSeries(catalog.series)
    else -> catalog.series.filter { it.categoryId == rowId }
}

/**
 * Series RECENTLY ADDED: release YEAR desc (stable within a year, cap [RECENT_CAP]). Xtream has no
 * per-series added-timestamp (see [IptvSeries.releaseDate]) — this is the honest approximation.
 */
fun recentlyAddedSeries(series: List<IptvSeries>): List<IptvSeries> =
    series.sortedByDescending { it.releaseDate?.take(4)?.toIntOrNull() ?: Int.MIN_VALUE }.take(RECENT_CAP)

/**
 * The programme to show under a channel in the EPG list (redesign T14): the entry whose window
 * contains [nowUnixSeconds], else the list's first entry (short EPG is usually "now + next"), else
 * null (portal sent nothing — UI shows "No program info").
 */
fun pickNowPlaying(programs: List<IptvEpgProgram>, nowUnixSeconds: Long): IptvEpgProgram? =
    programs.firstOrNull { program ->
        val start = program.startUnixSeconds
        val end = program.endUnixSeconds
        start != null && end != null && nowUnixSeconds in start..end
    } ?: programs.firstOrNull()

/**
 * Round 21 (EPG Now/Next): the next programme after [nowUnixSeconds] — the earliest-starting one
 * whose start is strictly after now. Null when nothing upcoming is known (or no start times).
 */
fun pickNextUp(programs: List<IptvEpgProgram>, nowUnixSeconds: Long): IptvEpgProgram? =
    programs.filter { (it.startUnixSeconds ?: Long.MIN_VALUE) > nowUnixSeconds }
        .minByOrNull { it.startUnixSeconds ?: Long.MAX_VALUE }

/**
 * "Last updated: X" freshness label in ENGLISH.
 *
 * The phone renders `IptvLabels.iptvFreshnessLabel` instead, which is the same rule against
 * translated resources. This one is kept because it is pure — no Android, no resources — so the
 * rule itself stays unit-testable, and it is the wording the desktop build would use.
 */
fun formatAgo(thenMs: Long?, nowMs: Long): String {
    if (thenMs == null) return "never"
    val minutes = (nowMs - thenMs) / 60_000
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 24 * 60 -> "${minutes / 60} h ago"
        minutes < 48 * 60 -> "1 day ago"
        else -> "${minutes / (24 * 60)} days ago"
    }
}

/** "MM:SS" (or "H:MM:SS" past an hour) for the player's seek-bar time labels. Negative clamps to 0:00. */
fun formatMs(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

/** Case-insensitive contains filter on [name]; a blank query returns [items] unchanged. */
fun <T> filterByQuery(items: List<T>, query: String, name: (T) -> String): List<T> {
    val q = query.trim()
    if (q.isEmpty()) return items
    return items.filter { name(it).contains(q, ignoreCase = true) }
}

private fun List<IptvMovie>.visibleMovies(hideAdult: Boolean): List<IptvMovie> =
    if (hideAdult) filterNot { it.isAdult } else this

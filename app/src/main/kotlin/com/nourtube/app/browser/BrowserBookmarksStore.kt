package com.nourtube.app.browser

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** A page the user deliberately saved. */
data class BrowserBookmark(val url: String, val title: String)

/** One tile on the New Tab page: a site, how often it was visited, and whether it's pinned. */
data class TopSite(val url: String, val title: String, val visits: Int, val isPinned: Boolean)

private val KEY_BOOKMARKS = stringPreferencesKey("browser_bookmarks")
private val KEY_VISIT_COUNTS = stringPreferencesKey("browser_visit_counts")
private val KEY_PINNED = stringPreferencesKey("browser_pinned_sites")
private val KEY_HIDDEN = stringPreferencesKey("browser_hidden_sites")

private const val MAX_BOOKMARKS = 200
private const val MAX_TRACKED_SITES = 60

/** How many tiles the New Tab page shows (the last slot is always "Add", so 7 real ones). */
const val TOP_SITE_SLOTS = 7

/**
 * Bookmarks plus the New Tab page's "Top sites" ranking, both persisted in the browser's existing
 * DataStore file (no new Hilt provider — [BrowserHistoryDataStore] already exists for this).
 *
 * **Why visit counts live here and not in [BrowserHistoryStore]:** history is deduplicated by URL and
 * capped at 60 entries, so it can tell you *what* you visited but not *how often*. Top sites need
 * frequency, and they need it per **host** — you visit `youtube.com/watch?v=…` a hundred times and
 * never the same URL twice, so ranking by URL would rank nothing. [recordVisit] counts hosts.
 *
 * Encoding mirrors the history store's: newline-separated records, tab-separated fields, every field
 * sanitized on the way in so the format stays unambiguous. All encode/decode is pure and testable.
 */
@Singleton
class BrowserBookmarksStore @Inject constructor(
    @BrowserHistoryDataStore private val dataStore: DataStore<Preferences>,
) {
    val bookmarks: Flow<List<BrowserBookmark>> =
        dataStore.data.map { decodeBookmarks(it[KEY_BOOKMARKS]) }

    /**
     * Top sites for the New Tab page: pinned sites first (in the order they were pinned), then the
     * most-visited hosts, minus anything the user removed, capped at [TOP_SITE_SLOTS].
     */
    val topSites: Flow<List<TopSite>> = dataStore.data.map { prefs ->
        val counts = decodeVisitCounts(prefs[KEY_VISIT_COUNTS])
        val pinned = decodeUrlList(prefs[KEY_PINNED])
        val hidden = decodeUrlList(prefs[KEY_HIDDEN]).toSet()
        rankTopSites(counts, pinned, hidden)
    }

    suspend fun addBookmark(url: String, title: String) {
        val cleanUrl = sanitize(url)
        if (cleanUrl.isBlank()) return
        dataStore.edit { prefs ->
            val current = decodeBookmarks(prefs[KEY_BOOKMARKS])
            if (current.any { it.url == cleanUrl }) return@edit
            val entry = BrowserBookmark(cleanUrl, sanitize(title).ifBlank { hostOf(cleanUrl) })
            prefs[KEY_BOOKMARKS] = encodeBookmarks((listOf(entry) + current).take(MAX_BOOKMARKS))
        }
    }

    suspend fun removeBookmark(url: String) {
        val cleanUrl = sanitize(url)
        dataStore.edit { prefs ->
            val current = decodeBookmarks(prefs[KEY_BOOKMARKS])
            prefs[KEY_BOOKMARKS] = encodeBookmarks(current.filterNot { it.url == cleanUrl })
        }
    }

    /** Count a visit against the page's host, for the top-sites ranking. */
    suspend fun recordVisit(url: String, title: String) {
        val host = hostOf(sanitize(url))
        if (host.isBlank() || !url.startsWith("http")) return
        dataStore.edit { prefs ->
            val counts = decodeVisitCounts(prefs[KEY_VISIT_COUNTS]).toMutableList()
            val index = counts.indexOfFirst { it.host == host }
            if (index >= 0) {
                val existing = counts[index]
                counts[index] = existing.copy(
                    visits = existing.visits + 1,
                    // Keep the newest non-blank title, so a tile is labelled by the site, not by
                    // whichever article happened to be the first page visited on it.
                    title = sanitize(title).ifBlank { existing.title },
                )
            } else {
                counts += SiteVisits(host, sanitize(title).ifBlank { host }, 1)
            }
            prefs[KEY_VISIT_COUNTS] = encodeVisitCounts(
                counts.sortedByDescending { it.visits }.take(MAX_TRACKED_SITES),
            )
        }
    }

    /** Pin a site to the New Tab page so it holds its slot regardless of how often it's visited. */
    suspend fun pinSite(url: String) = editUrlList(KEY_PINNED) { it + sanitize(url) }

    suspend fun unpinSite(url: String) = editUrlList(KEY_PINNED) { list -> list - sanitize(url) }

    /** Remove a tile. Hidden sites stay hidden even if they keep being visited. */
    suspend fun hideSite(url: String) = editUrlList(KEY_HIDDEN) { it + sanitize(url) }

    /**
     * Forget the New Tab page's tiles.
     *
     * Clears visit counts **and pins**. Pins used to survive this, which meant a pinned site stayed
     * on the home page after "clear browsing data" with no way to shift it — the bug the owner hit
     * in 0.21.0, made worse by long-press silently pinning whatever it touched.
     *
     * **Hidden sites are deliberately kept.** A removed tile is a standing instruction, not browsing
     * data; clearing it here would make every site the user has ever removed come back the next time
     * they visited it.
     */
    suspend fun clearTopSites() {
        dataStore.edit {
            it[KEY_VISIT_COUNTS] = ""
            it[KEY_PINNED] = ""
        }
    }

    private suspend fun editUrlList(
        key: Preferences.Key<String>,
        transform: (List<String>) -> List<String>,
    ) {
        dataStore.edit { prefs ->
            prefs[key] = encodeUrlList(transform(decodeUrlList(prefs[key])).distinct())
        }
    }
}

/** A host and how many times it was visited, with the most recent page title seen on it. */
internal data class SiteVisits(val host: String, val title: String, val visits: Int)

/**
 * Pinned sites first (pin order preserved), then most-visited, excluding [hidden], capped at
 * [TOP_SITE_SLOTS]. A pinned site that was never visited still appears — that's the point of pinning.
 * Pure.
 */
internal fun rankTopSites(
    counts: List<SiteVisits>,
    pinned: List<String>,
    hidden: Set<String>,
): List<TopSite> {
    val byHost = counts.associateBy { it.host }
    // The owner's own site leads the pinned list unless they explicitly removed it, so it holds the
    // first tile from a fresh install onward without having to earn visits.
    val effectivePinned = if (hostOf(OWNER_SITE_URL) in hidden) pinned else {
        listOf(OWNER_SITE_URL) + pinned.filterNot { hostOf(it) == hostOf(OWNER_SITE_URL) }
    }
    val pinnedTiles = effectivePinned.mapNotNull { pin ->
        val host = hostOf(pin)
        if (host in hidden) return@mapNotNull null
        val seen = byHost[host]
        TopSite(
            url = "https://$host",
            title = seen?.title?.ifBlank { host } ?: host,
            visits = seen?.visits ?: 0,
            isPinned = true,
        )
    }
    val pinnedHosts = pinnedTiles.map { hostOf(it.url) }.toSet()
    val rest = counts
        .filterNot { it.host in pinnedHosts || it.host in hidden }
        .sortedByDescending { it.visits }
        .map { TopSite("https://${it.host}", it.title.ifBlank { it.host }, it.visits, isPinned = false) }
    return (pinnedTiles + rest).take(TOP_SITE_SLOTS)
}

/**
 * The tiles a brand-new install shows, before any browsing has happened. Derived from the original
 * hardcoded [BROWSER_SHORTCUTS] so the New Tab page is never empty on first open — real visits push
 * these out as soon as there are any.
 */
fun defaultTopSites(): List<TopSite> =
    BROWSER_SHORTCUTS.take(TOP_SITE_SLOTS).map { TopSite(it.url, it.name, visits = 0, isPinned = false) }

private fun sanitize(value: String): String = value.replace('\t', ' ').replace('\n', ' ').trim()

internal fun encodeBookmarks(entries: List<BrowserBookmark>): String =
    entries.joinToString("\n") { it.url + "\t" + it.title }

internal fun decodeBookmarks(raw: String?): List<BrowserBookmark> =
    raw?.split("\n")?.mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        val parts = line.split("\t", limit = 2)
        BrowserBookmark(parts[0], parts.getOrElse(1) { parts[0] })
    }.orEmpty()

internal fun encodeVisitCounts(entries: List<SiteVisits>): String =
    entries.joinToString("\n") { it.host + "\t" + it.visits + "\t" + it.title }

internal fun decodeVisitCounts(raw: String?): List<SiteVisits> =
    raw?.split("\n")?.mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        val parts = line.split("\t", limit = 3)
        val host = parts[0].takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val visits = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
        SiteVisits(host, parts.getOrElse(2) { host }, visits)
    }.orEmpty()

internal fun encodeUrlList(urls: List<String>): String = urls.joinToString("\n")

internal fun decodeUrlList(raw: String?): List<String> =
    raw?.split("\n")?.filter { it.isNotBlank() }.orEmpty()

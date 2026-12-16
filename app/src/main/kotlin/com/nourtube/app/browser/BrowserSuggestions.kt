package com.nourtube.app.browser

/**
 * One row in the omnibox's suggestion list. Every row says *why* it's offered ([kind]) so the UI can
 * give it a matching icon and subtitle instead of an undifferentiated list of strings.
 */
data class OmniboxSuggestion(
    /** What the row shows on its first line. */
    val title: String,
    /** Second line — the URL, or the reason this row is here. */
    val subtitle: String,
    /** What tapping the row does: load this, or (for [Kind.PLAY]) open it in NourTube's player. */
    val target: String,
    val kind: Kind,
) {
    enum class Kind {
        /** The typed text is a video link — offer NourTube's own player instead of the site. */
        PLAY,

        /** A page already open in another tab — switching beats loading it a second time. */
        OPEN_TAB,

        /** A previously visited page. */
        HISTORY,

        /** A saved bookmark. */
        BOOKMARK,

        /** The clipboard holds a URL — one tap to go there. */
        CLIPBOARD,

        /** Fall back to a web search for the typed text. */
        SEARCH,
    }
}

/** Most rows the omnibox will show at once. Beyond this the list stops being scannable. */
private const val MAX_SUGGESTIONS = 8

/** Per-source caps, so one big history doesn't crowd out bookmarks and open tabs. */
private const val MAX_HISTORY_SUGGESTIONS = 4
private const val MAX_BOOKMARK_SUGGESTIONS = 2
private const val MAX_TAB_SUGGESTIONS = 2

/**
 * Builds the omnibox suggestion list for [query], merging every source the browser knows about.
 *
 * Ordering is by usefulness, not by source: a video link the user can open in NourTube's real player
 * always wins, then already-open tabs (switching is cheaper than loading), then bookmarks and
 * history, then the clipboard, and finally a plain web search as the guaranteed-useful last row.
 * De-duplicated by target so a page that is bookmarked *and* in history *and* open in a tab appears
 * once, keeping its highest-priority row.
 *
 * Pure — no Android, no I/O, no time — so the whole ranking is directly unit-testable.
 */
fun buildOmniboxSuggestions(
    query: String,
    history: List<BrowserHistoryEntry>,
    bookmarks: List<BrowserBookmark>,
    openTabs: List<OpenTabSummary>,
    clipboard: String?,
): List<OmniboxSuggestion> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return emptyList()

    val out = mutableListOf<OmniboxSuggestion>()

    // 1. A video link beats everything: this is the one thing NourTube does that Chrome can't.
    detectVideo(normalizeBrowserInput(trimmed))?.let { detected ->
        val label = when (detected) {
            is DetectedVideo.YouTube -> "Play in NourTube"
            is DetectedVideo.DirectMedia -> "Play in NourTube"
            is DetectedVideo.UnsupportedSite -> null
        }
        if (label != null) {
            out += OmniboxSuggestion(
                title = label,
                subtitle = stripScheme(normalizeBrowserInput(trimmed)),
                target = normalizeBrowserInput(trimmed),
                kind = OmniboxSuggestion.Kind.PLAY,
            )
        }
    }

    // 2. Already-open tabs — switching to one is instant, loading it again is not.
    openTabs.filter { it.matches(trimmed) }
        .take(MAX_TAB_SUGGESTIONS)
        .forEach { tab ->
            out += OmniboxSuggestion(
                title = tab.title.ifBlank { stripScheme(tab.url) },
                subtitle = "Open tab",
                target = tab.url,
                kind = OmniboxSuggestion.Kind.OPEN_TAB,
            )
        }

    // 3. Bookmarks — deliberately saved, so they rank above incidental history.
    bookmarks.filter { it.matches(trimmed) }
        .take(MAX_BOOKMARK_SUGGESTIONS)
        .forEach { bookmark ->
            out += OmniboxSuggestion(
                title = bookmark.title.ifBlank { stripScheme(bookmark.url) },
                subtitle = "Bookmark · " + stripScheme(bookmark.url),
                target = bookmark.url,
                kind = OmniboxSuggestion.Kind.BOOKMARK,
            )
        }

    // 4. History, newest first (the store already keeps it in that order).
    history.filter { it.matches(trimmed) }
        .take(MAX_HISTORY_SUGGESTIONS)
        .forEach { entry ->
            out += OmniboxSuggestion(
                title = entry.title.ifBlank { stripScheme(entry.url) },
                subtitle = stripScheme(entry.url),
                target = entry.url,
                kind = OmniboxSuggestion.Kind.HISTORY,
            )
        }

    // 5. The clipboard, but only when it holds a URL the user hasn't already typed.
    clipboard?.trim()
        ?.takeIf { it.isNotBlank() && looksLikeUrl(it) && it != trimmed }
        ?.let { pasted ->
            out += OmniboxSuggestion(
                title = "Paste & go",
                subtitle = stripScheme(pasted),
                target = normalizeBrowserInput(pasted),
                kind = OmniboxSuggestion.Kind.CLIPBOARD,
            )
        }

    // 6. A web search always closes the list, so there is never a dead end.
    out += OmniboxSuggestion(
        title = trimmed,
        subtitle = if (looksLikeUrl(trimmed)) "Go to site" else "Search",
        target = normalizeBrowserInput(trimmed),
        kind = OmniboxSuggestion.Kind.SEARCH,
    )

    return out.distinctBy { it.kind to it.target }
        .distinctBy { if (it.kind == OmniboxSuggestion.Kind.PLAY) "play:" + it.target else it.target }
        .take(MAX_SUGGESTIONS)
}

/** A tab that's already open, as the suggestion builder sees it (no Android types). */
data class OpenTabSummary(val id: Long, val url: String, val title: String)

private fun OpenTabSummary.matches(query: String) = matchesQuery(query, url, title)

private fun BrowserHistoryEntry.matches(query: String) = matchesQuery(query, url, title)

private fun BrowserBookmark.matches(query: String) = matchesQuery(query, url, title)

/**
 * Whether a row should be offered for [query]. Case-insensitive substring over both the URL and the
 * title, so typing "ahly" finds `ahly.com` and typing "قمة" finds an Arabic page title. Deliberately
 * not fuzzy: on a phone keyboard, fuzzy matching surfaces confusing rows more often than it saves a
 * keystroke.
 */
private fun matchesQuery(query: String, url: String, title: String): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return false
    return url.lowercase().contains(q) || title.lowercase().contains(q)
}

/** `https://www.filgoal.com/x` -> `filgoal.com/x`. Subtitles read better without the boilerplate. */
internal fun stripScheme(url: String): String =
    url.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

/** Heuristic used by both the clipboard row and the search/go label. Matches [normalizeBrowserInput]. */
internal fun looksLikeUrl(text: String): Boolean {
    val t = text.trim()
    if (t.startsWith("http://") || t.startsWith("https://")) return true
    return !t.contains(' ') && t.contains('.')
}

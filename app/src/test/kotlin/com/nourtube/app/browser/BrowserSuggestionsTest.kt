package com.nourtube.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSuggestionsTest {

    private val history = listOf(
        BrowserHistoryEntry("https://www.ahly.com/news", "الأهلي — أخبار"),
        BrowserHistoryEntry("https://www.filgoal.com/matches", "FilGoal Matches"),
    )
    private val bookmarks = listOf(BrowserBookmark("https://www.ahly.com/fixtures", "Ahly fixtures"))
    private val openTabs = listOf(OpenTabSummary(1L, "https://ahlytv.example/live", "Ahly TV — بث مباشر"))

    @Test
    fun `an empty query offers nothing`() {
        assertTrue(buildOmniboxSuggestions("", history, bookmarks, openTabs, null).isEmpty())
        assertTrue(buildOmniboxSuggestions("   ", history, bookmarks, openTabs, null).isEmpty())
    }

    @Test
    fun `a video link is promoted above everything else`() {
        val result = buildOmniboxSuggestions(
            query = "https://www.youtube.com/watch?v=kgaIClin81c",
            history = history,
            bookmarks = bookmarks,
            openTabs = openTabs,
            clipboard = null,
        )
        assertEquals(OmniboxSuggestion.Kind.PLAY, result.first().kind)
        assertEquals("Play in NourTube", result.first().title)
    }

    @Test
    fun `open tabs outrank bookmarks, which outrank history`() {
        val kinds = buildOmniboxSuggestions("ahly", history, bookmarks, openTabs, null).map { it.kind }
        val tabAt = kinds.indexOf(OmniboxSuggestion.Kind.OPEN_TAB)
        val bookmarkAt = kinds.indexOf(OmniboxSuggestion.Kind.BOOKMARK)
        val historyAt = kinds.indexOf(OmniboxSuggestion.Kind.HISTORY)
        assertTrue("open tab should come first, got $kinds", tabAt in 0 until bookmarkAt)
        assertTrue("bookmark should beat history, got $kinds", bookmarkAt in 0 until historyAt)
    }

    @Test
    fun `matching is case-insensitive and works on Arabic titles`() {
        val result = buildOmniboxSuggestions("الأهلي", history, emptyList(), emptyList(), null)
        assertTrue(result.any { it.target == "https://www.ahly.com/news" })

        val upper = buildOmniboxSuggestions("FILGOAL", history, emptyList(), emptyList(), null)
        assertTrue(upper.any { it.target == "https://www.filgoal.com/matches" })
    }

    @Test
    fun `a search row always closes the list so there is never a dead end`() {
        val result = buildOmniboxSuggestions("nothing matches this", history, bookmarks, openTabs, null)
        assertEquals(OmniboxSuggestion.Kind.SEARCH, result.last().kind)
        assertTrue(result.last().target.startsWith("https://www.google.com/search?q="))
    }

    @Test
    fun `a bare host is offered as a site, not a search`() {
        val result = buildOmniboxSuggestions("filgoal.com", emptyList(), emptyList(), emptyList(), null)
        assertEquals("Go to site", result.last().subtitle)
        assertEquals("https://filgoal.com", result.last().target)
    }

    @Test
    fun `the clipboard is offered only when it holds a url the user has not already typed`() {
        val withUrl = buildOmniboxSuggestions("ahly", history, bookmarks, openTabs, "https://fb.watch/qX2mN")
        assertTrue(withUrl.any { it.kind == OmniboxSuggestion.Kind.CLIPBOARD })

        val withProse = buildOmniboxSuggestions("ahly", history, bookmarks, openTabs, "just some copied text")
        assertTrue(withProse.none { it.kind == OmniboxSuggestion.Kind.CLIPBOARD })

        val alreadyTyped = buildOmniboxSuggestions(
            "https://fb.watch/qX2mN", history, bookmarks, openTabs, "https://fb.watch/qX2mN",
        )
        assertTrue(alreadyTyped.none { it.kind == OmniboxSuggestion.Kind.CLIPBOARD })
    }

    @Test
    fun `the list stays short enough to scan`() {
        val manyEntries = (1..40).map { BrowserHistoryEntry("https://site$it.example/ahly", "Ahly page $it") }
        val result = buildOmniboxSuggestions("ahly", manyEntries, bookmarks, openTabs, "https://x.example")
        assertTrue("expected at most 8 rows, got ${result.size}", result.size <= 8)
    }

    @Test
    fun `stripScheme drops the boilerplate a subtitle does not need`() {
        assertEquals("filgoal.com/matches", stripScheme("https://www.filgoal.com/matches/"))
        assertEquals("example.org", stripScheme("http://example.org"))
    }
}

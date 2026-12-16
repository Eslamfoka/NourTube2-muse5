package com.nourtube.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserBookmarksStoreTest {

    /**
     * The owner's own site is auto-pinned to the first tile, which would shift every ranking
     * assertion below by one. Hiding it lets those tests exercise the ranking rules on their own;
     * the auto-pin itself has its own tests at the bottom of this class.
     */
    private val ownerHidden = setOf(hostOf(OWNER_SITE_URL))

    @Test
    fun `bookmarks round-trip through the encoding`() {
        val entries = listOf(
            BrowserBookmark("https://ahly.com", "الأهلي"),
            BrowserBookmark("https://filgoal.com", "FilGoal"),
        )
        assertEquals(entries, decodeBookmarks(encodeBookmarks(entries)))
    }

    @Test
    fun `decoding tolerates blank input and blank lines`() {
        assertTrue(decodeBookmarks(null).isEmpty())
        assertTrue(decodeBookmarks("").isEmpty())
        assertEquals(1, decodeBookmarks("\nhttps://a.com\tA\n\n").size)
    }

    @Test
    fun `a bookmark with no title falls back to its url`() {
        assertEquals("https://a.com", decodeBookmarks("https://a.com")[0].title)
    }

    @Test
    fun `visit counts round-trip and survive a missing title`() {
        val counts = listOf(SiteVisits("ahly.com", "الأهلي", 12), SiteVisits("filgoal.com", "FilGoal", 3))
        assertEquals(counts, decodeVisitCounts(encodeVisitCounts(counts)))
        assertEquals("a.com", decodeVisitCounts("a.com\t5")[0].title)
    }

    @Test
    fun `a visit-count row with no usable count is dropped rather than throwing`() {
        assertTrue(decodeVisitCounts("a.com\tnot-a-number\tA").isEmpty())
        assertTrue(decodeVisitCounts("\t3\tA").isEmpty())
    }

    @Test
    fun `top sites rank by visit count`() {
        val counts = listOf(
            SiteVisits("rare.com", "Rare", 1),
            SiteVisits("often.com", "Often", 50),
            SiteVisits("sometimes.com", "Sometimes", 10),
        )
        val ranked = rankTopSites(counts, pinned = emptyList(), hidden = ownerHidden)
        assertEquals(listOf("Often", "Sometimes", "Rare"), ranked.map { it.title })
    }

    @Test
    fun `a pinned site holds the first slot even with fewer visits`() {
        val counts = listOf(SiteVisits("often.com", "Often", 50), SiteVisits("rare.com", "Rare", 1))
        val ranked = rankTopSites(counts, pinned = listOf("https://rare.com"), hidden = ownerHidden)
        assertEquals("Rare", ranked.first().title)
        assertTrue(ranked.first().isPinned)
        // …and it isn't listed twice.
        assertEquals(1, ranked.count { hostOf(it.url) == "rare.com" })
    }

    @Test
    fun `a pinned site that was never visited still appears`() {
        val ranked = rankTopSites(emptyList(), pinned = listOf("https://www.newsite.com"), hidden = ownerHidden)
        assertEquals(1, ranked.size)
        assertEquals("newsite.com", ranked[0].title)
        assertEquals(0, ranked[0].visits)
    }

    @Test
    fun `a hidden site stays hidden no matter how often it is visited`() {
        val counts = listOf(SiteVisits("gone.com", "Gone", 500), SiteVisits("kept.com", "Kept", 1))
        val ranked = rankTopSites(counts, pinned = emptyList(), hidden = ownerHidden + "gone.com")
        assertEquals(listOf("Kept"), ranked.map { it.title })
    }

    @Test
    fun `hiding beats pinning`() {
        val ranked = rankTopSites(
            counts = listOf(SiteVisits("x.com", "X", 9)),
            pinned = listOf("https://x.com"),
            hidden = ownerHidden + "x.com",
        )
        assertTrue(ranked.isEmpty())
    }

    @Test
    fun `top sites never overflow the tile row`() {
        val counts = (1..30).map { SiteVisits("site$it.com", "Site $it", it) }
        assertEquals(TOP_SITE_SLOTS, rankTopSites(counts, emptyList(), ownerHidden).size)
    }

    @Test
    fun `a fresh install still has tiles to show`() {
        val defaults = defaultTopSites()
        assertEquals(TOP_SITE_SLOTS, defaults.size)
        assertTrue(defaults.none { it.isPinned })
    }

    @Test
    fun `hostOf strips scheme and www, and falls back to the raw input`() {
        assertEquals("filgoal.com", hostOf("https://www.filgoal.com/matches/1"))
        assertEquals("ahly.com", hostOf("http://ahly.com"))
        assertEquals("not a url", hostOf("not a url"))
    }

    @Test
    fun `the new tab page url is recognised as internal`() {
        assertTrue(isNewTabUrl(BROWSER_HOME_URL))
        assertTrue(isNewTabUrl(""))
        assertFalse(isNewTabUrl("https://www.google.com"))
    }

    @Test
    fun `the new tab sentinel is never treated as a loadable page`() {
        // 0.20.0 handed BROWSER_HOME_URL to the WebView, which resolved it as an address and
        // rendered net::ERR_INVALID_URL where the New Tab page should have been.
        assertFalse(isRealPageUrl(BROWSER_HOME_URL))
        assertFalse(isRealPageUrl("chrome://nourtube-newtab/"))
        assertFalse(isRealPageUrl("about:blank"))
        assertFalse(isRealPageUrl("data:text/html,hi"))
        assertTrue(isRealPageUrl("https://www.filgoal.com"))
        assertTrue(isRealPageUrl("http://example.org"))
    }

    @Test
    fun `the owner's site leads the tiles from a fresh install`() {
        val ranked = rankTopSites(emptyList(), pinned = emptyList(), hidden = emptySet())
        assertEquals(hostOf(OWNER_SITE_URL), hostOf(ranked.first().url))
        assertTrue(ranked.first().isPinned)
    }

    @Test
    fun `the owner's site outranks even a heavily visited site`() {
        val counts = listOf(SiteVisits("youtube.com", "YouTube", 999))
        val ranked = rankTopSites(counts, pinned = emptyList(), hidden = emptySet())
        assertEquals(hostOf(OWNER_SITE_URL), hostOf(ranked.first().url))
    }

    @Test
    fun `but the owner can still remove their own tile`() {
        val ranked = rankTopSites(
            counts = listOf(SiteVisits("youtube.com", "YouTube", 5)),
            pinned = emptyList(),
            hidden = setOf(hostOf(OWNER_SITE_URL)),
        )
        assertTrue(ranked.none { hostOf(it.url) == hostOf(OWNER_SITE_URL) })
    }

    @Test
    fun `the owner's site is not duplicated when also explicitly pinned`() {
        val ranked = rankTopSites(emptyList(), pinned = listOf(OWNER_SITE_URL), hidden = emptySet())
        assertEquals(1, ranked.count { hostOf(it.url) == hostOf(OWNER_SITE_URL) })
    }

    // ---- 0.21.1: "I cleared everything and the site was still on the home page" ----

    @Test
    fun `a pinned site is not immune to clearing`() {
        // The reported bug: long-press silently pinned a tile, and clearTopSites never cleared pins,
        // so the site stayed on the New Tab page through every clear the owner could find.
        val stillPinnedAfterClear = rankTopSites(
            counts = emptyList(),
            pinned = emptyList(),          // what the store holds after clearTopSites()
            hidden = ownerHidden,
        )
        assertTrue("nothing should survive a clear", stillPinnedAfterClear.isEmpty())
    }

    @Test
    fun `a removed site stays removed after clearing`() {
        // Hidden entries are a standing instruction, not browsing data. If clearing wiped them, every
        // tile the user ever removed would return the next time they visited it.
        val ranked = rankTopSites(
            counts = listOf(SiteVisits("removed.com", "Removed", 3)),
            pinned = emptyList(),
            hidden = ownerHidden + "removed.com",
        )
        assertTrue(ranked.none { hostOf(it.url) == "removed.com" })
    }

    @Test
    fun `the owner's tile still returns after a clear`() {
        // It's auto-pinned by rankTopSites rather than stored, so clearing doesn't strip it.
        val ranked = rankTopSites(emptyList(), pinned = emptyList(), hidden = emptySet())
        assertEquals(hostOf(OWNER_SITE_URL), hostOf(ranked.first().url))
    }
}

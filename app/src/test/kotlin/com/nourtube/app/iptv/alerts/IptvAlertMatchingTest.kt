package com.nourtube.app.iptv.alerts

import com.nourtube.app.iptv.IptvEpgProgram
import com.nourtube.app.iptv.IptvMovie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvAlertMatchingTest {

    private fun program(title: String, startsInSeconds: Long, now: Long = NOW) = IptvEpgProgram(
        id = title,
        title = title,
        description = "",
        startUnixSeconds = now + startsInSeconds,
        endUnixSeconds = now + startsInSeconds + 7200,
    )

    private companion object { const val NOW = 1_800_000_000L }

    // ---- fixture detection ----

    @Test
    fun `recognises a fixture in the languages the portal actually uses`() {
        assertTrue(looksLikeMatchTitle("Al Ahly vs Zamalek"))
        assertTrue(looksLikeMatchTitle("Real Madrid VS Barcelona"))
        assertTrue(looksLikeMatchTitle("Liverpool v Everton"))
        assertTrue(looksLikeMatchTitle("الأهلي ضد الزمالك"))
    }

    @Test
    fun `does not split a club name on a stray letter`() {
        // The reason separators are matched with surrounding spaces.
        assertFalse(looksLikeMatchTitle("Chelsea"))
        assertFalse(looksLikeMatchTitle("Aston Villa"))
        assertFalse(looksLikeMatchTitle("News at 9"))
    }

    @Test
    fun `needs something on both sides`() {
        assertFalse(looksLikeMatchTitle("vs"))
        assertFalse(looksLikeMatchTitle("Live vs "))
        assertFalse(looksLikeMatchTitle(" vs Zamalek".take(4)))
        // Single letters aren't team names — a real fixture always has words on both sides.
        assertFalse(looksLikeMatchTitle("A vs B"))
    }

    // ---- alert windows ----

    @Test
    fun `a kick-off inside the lead window is announced`() {
        val alerts = matchAlertsFor("1", "beIN 1", "10", listOf(program("Ahly vs Zamalek", 4 * 60)), NOW)
        assertEquals(1, alerts.size)
        assertEquals(MatchAlertKind.StartingSoon, alerts[0].kind)
    }

    @Test
    fun `a kick-off one poll away is announced too, so it can't fall between runs`() {
        // Lead is 5 min and polling is 15, so a match 18 minutes out must already be claimed —
        // otherwise the next run would be too late for it.
        val alerts = matchAlertsFor("1", "beIN 1", "10", listOf(program("Ahly vs Zamalek", 18 * 60)), NOW)
        assertEquals(1, alerts.size)
    }

    @Test
    fun `a match far in the future is not announced yet`() {
        val alerts = matchAlertsFor("1", "beIN 1", "10", listOf(program("Ahly vs Zamalek", 6 * 3600)), NOW)
        assertTrue(alerts.isEmpty())
    }

    @Test
    fun `a match that just started is still worth announcing`() {
        val alerts = matchAlertsFor("1", "beIN 1", "10", listOf(program("Ahly vs Zamalek", -3 * 60)), NOW)
        assertEquals(MatchAlertKind.JustStarted, alerts.single().kind)
    }

    @Test
    fun `a match long finished is not`() {
        val alerts = matchAlertsFor("1", "beIN 1", "10", listOf(program("Ahly vs Zamalek", -3 * 3600)), NOW)
        assertTrue(alerts.isEmpty())
    }

    @Test
    fun `non-fixture programmes are ignored`() {
        val alerts = matchAlertsFor("1", "beIN 1", "10", listOf(program("Sports News", 4 * 60)), NOW)
        assertTrue(alerts.isEmpty())
    }

    @Test
    fun `the dedupe key survives the portal rewording a fixture`() {
        // Portals re-word the same match between EPG refreshes; keying on title would announce twice.
        val a = matchAlertsFor("1", "beIN", "10", listOf(program("Ahly vs Zamalek", 4 * 60)), NOW).single()
        val b = matchAlertsFor("1", "beIN", "10", listOf(program("Al Ahly v Zamalek", 4 * 60)), NOW).single()
        assertEquals(a.dedupeKey, b.dedupeKey)
    }

    @Test
    fun `the key round-trips its start time for pruning`() {
        val alert = matchAlertsFor("7", "beIN", "10", listOf(program("Ahly vs Zamalek", 60)), NOW).single()
        assertEquals(NOW + 60, startTimeOfKey(alert.dedupeKey))
    }

    // ---- new episodes ----

    @Test
    fun `first sight of a series is a baseline, not news`() {
        assertNull(newEpisodeCount(previousCount = 0, currentCount = 24))
    }

    @Test
    fun `only a gain counts`() {
        assertEquals(2, newEpisodeCount(previousCount = 10, currentCount = 12))
        assertNull(newEpisodeCount(previousCount = 10, currentCount = 10))
    }

    @Test
    fun `a pruned season is not reported as negative news`() {
        assertNull(newEpisodeCount(previousCount = 30, currentCount = 12))
    }

    // ---- new movies ----

    private fun movie(id: String, added: Long, adult: Boolean = false) = IptvMovie(
        streamId = id, name = "Movie $id", iconUrl = null, categoryId = "1",
        containerExtension = "mp4", isAdult = adult, addedUnixSeconds = added,
    )

    @Test
    fun `a fresh install announces nothing — it records a baseline instead`() {
        val movies = listOf(movie("1", NOW - 100), movie("2", NOW - 50))
        assertTrue(newMoviesSince(movies, sinceUnixSeconds = 0).isEmpty())
        assertEquals(NOW - 50, newestAddedTimestamp(movies))
    }

    @Test
    fun `only films added since the last check, newest first`() {
        val movies = listOf(
            movie("old", NOW - 5_000),
            movie("newer", NOW - 100),
            movie("newest", NOW - 10),
        )
        val fresh = newMoviesSince(movies, sinceUnixSeconds = NOW - 1_000)
        assertEquals(listOf("newest", "newer"), fresh.map { it.streamId })
    }

    @Test
    fun `films with no timestamp are skipped rather than guessed at`() {
        assertTrue(newMoviesSince(listOf(movie("x", 0)), sinceUnixSeconds = NOW - 1_000).isEmpty())
    }

    @Test
    fun `adult titles are never announced`() {
        val movies = listOf(movie("a", NOW - 10, adult = true), movie("b", NOW - 10))
        assertEquals(listOf("b"), newMoviesSince(movies, NOW - 1_000).map { it.streamId })
    }

    @Test
    fun `the burst is capped so one portal refresh can't flood the shade`() {
        val movies = (1..40).map { movie("m$it", NOW - it) }
        assertEquals(5, newMoviesSince(movies, NOW - 1_000).size)
    }

    // ---- wording ----

    @Test
    fun `the alert says how long is left, or that it has started`() {
        val soon = matchAlertsFor("1", "beIN 1", "10", listOf(program("Ahly vs Zamalek", 4 * 60)), NOW).single()
        assertEquals("Starts in 4 min on beIN 1", matchAlertText(soon, NOW))

        val started = matchAlertsFor("1", "beIN 1", "10", listOf(program("Ahly vs Zamalek", -60)), NOW).single()
        assertEquals("Started now on beIN 1", matchAlertText(started, NOW))
    }

    // ---- store encoding ----

    @Test
    fun `series counts round-trip`() {
        val counts = mapOf("101" to 24, "102" to 8)
        assertEquals(counts, decodeCounts(encodeCounts(counts)))
        assertTrue(decodeCounts(null).isEmpty())
        assertTrue(decodeCounts("garbage-with-no-tab").isEmpty())
    }
}

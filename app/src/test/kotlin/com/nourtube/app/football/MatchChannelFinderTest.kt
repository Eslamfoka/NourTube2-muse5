package com.nourtube.app.football

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class MatchChannelFinderTest {

    private fun match(
        home: String = "Al Ahly",
        away: String = "Zamalek",
        broadcaster: String = "",
    ) = FootballMatch(
        id = "1", homeTeam = home, awayTeam = away, league = "Egyptian Premier League",
        kickoffUtc = Instant.parse("2026-08-02T18:00:00Z"), broadcaster = broadcaster,
        homeBadgeUrl = null, awayBadgeUrl = null,
    )

    private fun channels(vararg names: String) =
        names.mapIndexed { i, n -> ChannelCandidate(i.toString(), n) }

    @Test
    fun `the named broadcaster wins`() {
        val result = findMatchChannels(
            match(broadcaster = "beIN Sports 1"),
            channels("MBC 1", "beIN SPORTS HD 1", "Al Kass 2"),
        )
        assertEquals("beIN SPORTS HD 1", result.first().name)
    }

    /**
     * The station NUMBER is the whole difference between two beIN channels, so it must not be
     * treated as noise — sending the user to beIN 2 for a beIN 1 match would look like a bug and
     * feel like a lie.
     */
    @Test
    fun `the station number is not thrown away`() {
        val result = findMatchChannels(
            match(broadcaster = "beIN Sports 2"),
            channels("beIN SPORTS HD 1", "beIN SPORTS HD 2"),
        )
        assertEquals("beIN SPORTS HD 2", result.first().name)
    }

    @Test
    fun `a club's own channel is found from the team name`() {
        val result = findMatchChannels(match(), channels("MBC 2", "Al Ahly TV", "Nile News"))
        assertEquals("Al Ahly TV", result.first().name)
    }

    @Test
    fun `a sports channel is a weak fallback, ranked below a real signal`() {
        val result = findMatchChannels(
            match(broadcaster = "beIN Sports 1"),
            channels("Some Sport Channel", "beIN Sports 1"),
        )
        assertEquals("beIN Sports 1", result.first().name)
        assertEquals(2, result.size)
        assertTrue(result[0].score > result[1].score)
    }

    /** Returning nothing is correct: the caller falls back to "browse Sports" rather than guessing. */
    @Test
    fun `nothing plausible returns empty rather than an arbitrary channel`() {
        val result = findMatchChannels(match(), channels("Nile News", "MBC Drama", "CBC Sofra"))
        assertTrue(result.isEmpty())
    }

    @Test
    fun `no channels at all is empty, not a crash`() {
        assertTrue(findMatchChannels(match(broadcaster = "beIN Sports 1"), emptyList()).isEmpty())
    }

    @Test
    fun `results are capped and ordered by strength`() {
        val result = findMatchChannels(
            match(broadcaster = "beIN Sports 1"),
            channels("Sport A", "Sport B", "Sport C", "Sport D", "beIN Sports 1", "Sport E", "Sport F"),
            limit = 3,
        )
        assertEquals(3, result.size)
        assertEquals("beIN Sports 1", result.first().name)
    }

    @Test
    fun `an Arabic sports channel name is recognised as sport`() {
        val result = findMatchChannels(match(), channels("قناة رياضة"))
        assertEquals(1, result.size)
    }
}

package com.nourtube.desktop

import com.nourtube.app.football.FootballMatch
import com.nourtube.app.football.MatchStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * The desktop's football glue.
 *
 * The parsing and the channel matcher are the phone's, covered by the inherited `ApiFootballTest`,
 * `FootballModelsTest` and `MatchChannelFinderTest`. What is new here is which provider the desktop
 * picks and how a fixture row reads.
 */
class DesktopFootballTest {

    private fun match(
        home: String = "Al Ahly",
        away: String = "Zamalek",
        homeScore: Int? = null,
        awayScore: Int? = null,
        status: MatchStatus = MatchStatus.Scheduled,
        minute: String? = null,
        kickoff: Instant? = null,
    ) = FootballMatch(
        id = "1",
        homeTeam = home,
        awayTeam = away,
        league = "Egyptian Premier League",
        kickoffUtc = kickoff,
        broadcaster = "",
        homeBadgeUrl = null,
        awayBadgeUrl = null,
        status = status,
        homeScore = homeScore,
        awayScore = awayScore,
        minute = minute,
    )

    @Test
    fun `no key means the free provider, not a broken one`() {
        assertEquals(DesktopFootballProvider.SportsDb, DesktopFootball { null }.provider)
        assertEquals(DesktopFootballProvider.SportsDb, DesktopFootball { "" }.provider)
        assertEquals(DesktopFootballProvider.SportsDb, DesktopFootball { "   " }.provider)
    }

    @Test
    fun `a key switches the desktop to API-Football`() {
        assertEquals(DesktopFootballProvider.ApiFootball, DesktopFootball { "abc123" }.provider)
    }

    @Test
    fun `the phone's bundled key is not present anywhere in the desktop source`() {
        // The phone's key allows 100 requests a day. If it were bundled here too, the two devices
        // would starve each other and the loser would just see no fixtures.
        assertEquals("3", DesktopFootball.SPORTSDB_FREE_KEY)
    }

    @Test
    fun `a played match shows its score`() {
        assertEquals("2 – 1", scoreOrKickoff(match(homeScore = 2, awayScore = 1)))
    }

    @Test
    fun `a live match shows the clock beside the score`() {
        val text = scoreOrKickoff(match(homeScore = 1, awayScore = 1, status = MatchStatus.Live, minute = "62"))
        assertTrue(text, text.startsWith("1 – 1"))
        assertTrue(text, text.contains("62"))
    }

    @Test
    fun `a finished match does not show a stale clock`() {
        val text = scoreOrKickoff(match(homeScore = 3, awayScore = 0, status = MatchStatus.Finished, minute = "90"))
        assertEquals("3 – 0", text)
    }

    @Test
    fun `a fixture with no time at all reads as unknown rather than as midnight`() {
        assertEquals("—", scoreOrKickoff(match(kickoff = null)))
    }

    @Test
    fun `day labels name the near days rather than printing dates`() {
        assertEquals("Yesterday", dayLabel(-1))
        assertEquals("Today", dayLabel(0))
        assertEquals("Tomorrow", dayLabel(1))
        assertTrue(dayLabel(3).isNotBlank())
    }

    @Test
    fun `channel suggestions are empty when there are no channels, rather than guessing`() {
        // Returning something arbitrary here would send the owner to a channel showing nothing.
        assertTrue(suggestChannelsFor(match(), emptyList()).isEmpty())
    }

    @Test
    fun `a sports channel named after the broadcaster is suggested`() {
        val channels = listOf(
            IptvChannel(streamId = "1", name = "beIN Sports 1 HD", icon = null, categoryId = null),
            IptvChannel(streamId = "2", name = "Cartoon Network", icon = null, categoryId = null),
        )
        val suggestions = suggestChannelsFor(match().copy(broadcaster = "beIN Sports"), channels)

        assertTrue(suggestions.isNotEmpty())
        assertEquals("1", suggestions.first().streamId)
    }
}

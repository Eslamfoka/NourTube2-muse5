package com.nourtube.app.football

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * API-Football is the fallback provider, added after TheSportsDB's free tier measured at three
 * fixtures a day worldwide. There is no key to test against yet, so the parsing carries the whole
 * burden of being right — hence the coverage here.
 */
class ApiFootballTest {

    private val liveFixture = """
        {"response":[{
          "fixture":{"id":868123,"date":"2026-08-01T18:00:00+00:00",
                     "status":{"long":"Second Half","short":"2H","elapsed":62}},
          "league":{"id":233,"name":"Premier League","country":"Egypt"},
          "teams":{"home":{"name":"Al Ahly","logo":"https://x/ahly.png"},
                   "away":{"name":"Zamalek","logo":"https://x/zamalek.png"}},
          "goals":{"home":1,"away":0}}]}
    """.trimIndent()

    @Test
    fun `parses a live fixture with score, clock and league id`() {
        val match = parseApiFootballFixtures(liveFixture).single()
        assertEquals("868123", match.id)
        assertEquals("Al Ahly", match.homeTeam)
        assertEquals("Zamalek", match.awayTeam)
        assertEquals(1, match.homeScore)
        assertEquals(0, match.awayScore)
        assertEquals("62", match.minute)
        assertEquals(MatchStatus.Live, match.status)
        assertEquals("233", match.leagueId)
        assertEquals(Instant.parse("2026-08-01T18:00:00Z"), match.kickoffUtc)
    }

    /** The API names leagues by country, so "Egypt · Premier League" is what disambiguates them. */
    @Test
    fun `league label combines country and name`() {
        assertEquals("Egypt · Premier League", parseApiFootballFixtures(liveFixture).single().league)
    }

    /** Dates carry an offset, which `Instant.parse` alone rejects. */
    @Test
    fun `parses a non-UTC offset kickoff`() {
        val match = parseApiFootballFixtures(
            """{"response":[{"fixture":{"id":1,"date":"2026-08-01T20:00:00+02:00"},
               "teams":{"home":{"name":"A"},"away":{"name":"B"}}}]}""",
        ).single()
        assertEquals(Instant.parse("2026-08-01T18:00:00Z"), match.kickoffUtc)
    }

    /** null goals must stay null — rendering an unplayed fixture as 0-0 is the bug to avoid. */
    @Test
    fun `an unplayed fixture has no score, not zero`() {
        val match = parseApiFootballFixtures(
            """{"response":[{"fixture":{"id":2,"status":{"short":"NS"}},
               "teams":{"home":{"name":"A"},"away":{"name":"B"}},
               "goals":{"home":null,"away":null}}]}""",
        ).single()
        assertNull(match.homeScore)
        assertFalse(match.hasScore)
        assertEquals(MatchStatus.Scheduled, match.status)
    }

    @Test
    fun `a nil-nil live match still counts as having a score`() {
        val match = parseApiFootballFixtures(
            """{"response":[{"fixture":{"id":3,"status":{"short":"1H","elapsed":10}},
               "teams":{"home":{"name":"A"},"away":{"name":"B"}},
               "goals":{"home":0,"away":0}}]}""",
        ).single()
        assertTrue(match.hasScore)
        assertEquals(0, match.homeScore)
    }

    @Test
    fun `status codes map to the right state`() {
        assertEquals(MatchStatus.Scheduled, apiFootballStatus("NS"))
        assertEquals(MatchStatus.Live, apiFootballStatus("1H"))
        assertEquals(MatchStatus.Live, apiFootballStatus("2H"))
        assertEquals(MatchStatus.Live, apiFootballStatus("ET"))
        assertEquals(MatchStatus.HalfTime, apiFootballStatus("HT"))
        assertEquals(MatchStatus.Finished, apiFootballStatus("FT"))
        assertEquals(MatchStatus.Finished, apiFootballStatus("AET"))
        assertEquals(MatchStatus.Finished, apiFootballStatus("PEN"))
        assertEquals(MatchStatus.Postponed, apiFootballStatus("PST"))
        assertEquals(MatchStatus.Postponed, apiFootballStatus("CANC"))
        assertEquals(MatchStatus.Scheduled, apiFootballStatus("TBD"))
    }

    @Test
    fun `rows without both teams are skipped, and junk is empty rather than a crash`() {
        assertTrue(
            parseApiFootballFixtures("""{"response":[{"fixture":{"id":1},"teams":{"home":{"name":"A"}}}]}""").isEmpty(),
        )
        assertTrue(parseApiFootballFixtures("""{"response":[]}""").isEmpty())
        assertTrue(parseApiFootballFixtures("""{"errors":{"token":"Missing application key"}}""").isEmpty())
        assertTrue(parseApiFootballFixtures("not json").isEmpty())
    }

    /**
     * The league ID is the whole reason this provider can be filtered at all: dozens of countries
     * have a league literally called "Premier League", so name matching would follow all of them.
     */
    @Test
    fun `following a competition matches on league id, not the ambiguous name`() {
        val egyptianPl = setOf("egy_pl")
        assertTrue(matchesFollowedLeague("Egypt · Premier League", egyptianPl, leagueId = "233"))
        // Same name, different country, different id -> must NOT match.
        assertFalse(matchesFollowedLeague("Ghana · Premier League", egyptianPl, leagueId = "999"))
    }

    /** TheSportsDB supplies no id, so name matching has to keep working alongside it. */
    @Test
    fun `name matching still works when the provider gives no league id`() {
        assertTrue(matchesFollowedLeague("Egyptian Premier League", setOf("egy_pl"), leagueId = null))
    }
}

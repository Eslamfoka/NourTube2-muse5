package com.nourtube.app.football

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class FootballModelsTest {

    @Test
    fun `parses a scheduled fixture with kickoff, badges and broadcaster`() {
        val matches = parseFixtures(
            """
            {"events":[{
              "idEvent":"1234","strHomeTeam":"Al Ahly","strAwayTeam":"Zamalek",
              "strLeague":"Egyptian Premier League","dateEvent":"2026-08-02","strTime":"18:00:00",
              "strTVStation":"beIN SPORTS 1","strHomeTeamBadge":"https://x/a.png",
              "strAwayTeamBadge":"https://x/z.png","strStatus":"NS"
            }]}
            """.trimIndent(),
        )
        val match = matches.single()
        assertEquals("Al Ahly", match.homeTeam)
        assertEquals("Egyptian Premier League", match.league)
        assertEquals("beIN SPORTS 1", match.broadcaster)
        assertEquals(MatchStatus.Scheduled, match.status)
        assertEquals(Instant.parse("2026-08-02T18:00:00Z"), match.kickoffUtc)
        // No score yet -- and null, not 0, so the card can tell "unplayed" from "nil".
        assertNull(match.homeScore)
        assertFalse(match.hasScore)
    }

    @Test
    fun `a fixture with no time still parses, just without a clock`() {
        val match = parseFixtures(
            """{"events":[{"strHomeTeam":"A","strAwayTeam":"B","dateEvent":"2026-08-02","strTime":""}]}""",
        ).single()
        assertEquals(Instant.parse("2026-08-02T00:00:00Z"), match.kickoffUtc)
    }

    @Test
    fun `a fixture with no date at all parses with a null kickoff rather than being dropped`() {
        val match = parseFixtures("""{"events":[{"strHomeTeam":"A","strAwayTeam":"B"}]}""").single()
        assertNull(match.kickoffUtc)
        assertEquals("", match.kickoffLabel())
    }

    @Test
    fun `rows without both teams are skipped`() {
        assertTrue(parseFixtures("""{"events":[{"strHomeTeam":"A","strAwayTeam":""}]}""").isEmpty())
    }

    @Test
    fun `a null events array is an empty list, not a crash`() {
        assertTrue(parseFixtures("""{"events":null}""").isEmpty())
        assertTrue(parseFixtures("not json at all").isEmpty())
    }

    @Test
    fun `live scores read score and clock`() {
        val match = parseLiveScores(
            """
            {"events":[{"idEvent":"1234","strHomeTeam":"Al Ahly","strAwayTeam":"Zamalek",
              "intHomeScore":"1","intAwayScore":"0","strProgress":"62","strStatus":"2H"}]}
            """.trimIndent(),
        ).single()
        assertEquals(1, match.homeScore)
        assertEquals(0, match.awayScore)
        assertEquals("62", match.minute)
        assertEquals(MatchStatus.Live, match.status)
        assertTrue(match.hasScore)
    }

    /** TheSportsDB has shipped the live feed under more than one envelope key over the years. */
    @Test
    fun `live scores parse under either envelope key`() {
        val json = """{"strHomeTeam":"A","strAwayTeam":"B","intHomeScore":"2","intAwayScore":"2"}"""
        assertEquals(1, parseLiveScores("""{"livescore":[$json]}""").size)
        assertEquals(1, parseLiveScores("""{"events":[$json]}""").size)
    }

    @Test
    fun `a nil-nil live match is a score, not an absent one`() {
        val match = parseLiveScores(
            """{"events":[{"strHomeTeam":"A","strAwayTeam":"B","intHomeScore":"0","intAwayScore":"0","strProgress":"12"}]}""",
        ).single()
        assertTrue(match.hasScore)
        assertEquals(0, match.homeScore)
    }

    @Test
    fun `status reads finished, half time, postponed and a bare clock`() {
        assertEquals(MatchStatus.Finished, parseStatus("Match Finished", ""))
        assertEquals(MatchStatus.Finished, parseStatus("FT", ""))
        assertEquals(MatchStatus.HalfTime, parseStatus("HT", ""))
        assertEquals(MatchStatus.Postponed, parseStatus("Postponed", ""))
        assertEquals(MatchStatus.Scheduled, parseStatus("NS", ""))
        assertEquals(MatchStatus.Scheduled, parseStatus("", ""))
        // A bare number in the progress field IS the match clock.
        assertEquals(MatchStatus.Live, parseStatus("", "62"))
        assertEquals(MatchStatus.Live, parseStatus("", "90+3"))
    }

    // ---- follow filtering ----

    @Test
    fun `following a team matches it on either side, ignoring punctuation and club words`() {
        val teams = setOf("Al Ahly")
        assertTrue(matchesFollow("Al-Ahly SC", "Zamalek", "Some League", teams, emptySet()))
        assertTrue(matchesFollow("Zamalek", "AL AHLY", "Some League", teams, emptySet()))
        assertFalse(matchesFollow("Pyramids", "Zamalek", "Some League", teams, emptySet()))
    }

    /**
     * Feeds spell clubs inconsistently and a mismatch means the user's own team's score never shows,
     * so the normaliser gets its own coverage — including the two directions that must NOT collapse.
     */
    @Test
    fun `team normalisation ignores club words in either position`() {
        assertTrue("Al Ahly".equalsTeam("Al-Ahly SC"))
        assertTrue("Barcelona".equalsTeam("FC Barcelona"))
        assertTrue("Real Madrid".equalsTeam("Real Madrid CF"))
        assertTrue("Zamalek".equalsTeam("Zamalek SC"))
    }

    @Test
    fun `team normalisation keeps genuinely different clubs apart`() {
        assertFalse("Al Ahly".equalsTeam("Al Masry"))
        assertFalse("Manchester City".equalsTeam("Manchester United"))
        assertFalse("Real Madrid".equalsTeam("Real Betis"))
    }

    @Test
    fun `following a competition matches every fixture in it`() {
        val competitions = setOf("ucl")
        assertTrue(matchesFollow("Real Madrid", "Bayern", "UEFA Champions League", emptySet(), competitions))
        assertFalse(matchesFollow("Real Madrid", "Bayern", "Spanish La Liga", emptySet(), competitions))
    }

    /**
     * Following nothing means a wide net, not a blank screen -- this is also the very first render,
     * before any preference has been written.
     */
    @Test
    fun `following nothing shows everything`() {
        assertTrue(matchesFollow("A", "B", "Anything", emptySet(), emptySet()))
    }

    // ---- merging live scores onto fixtures ----

    private fun fixture(id: String, home: String, away: String) = FootballMatch(
        id = id, homeTeam = home, awayTeam = away, league = "L",
        kickoffUtc = Instant.parse("2026-08-02T18:00:00Z"), broadcaster = "beIN 1",
        homeBadgeUrl = null, awayBadgeUrl = null,
    )

    @Test
    fun `merge takes the score from the live feed by event id`() {
        val merged = mergeLive(
            listOf(fixture("1", "Al Ahly", "Zamalek")),
            listOf(fixture("1", "Al Ahly", "Zamalek").copy(homeScore = 2, awayScore = 1, minute = "70", status = MatchStatus.Live)),
        ).single()
        assertEquals(2, merged.homeScore)
        assertEquals("70", merged.minute)
        assertEquals(MatchStatus.Live, merged.status)
        // The live feed rarely carries the broadcaster; the day feed's value must survive.
        assertEquals("beIN 1", merged.broadcaster)
    }

    /** Ids disagree across feeds often enough that falling back to team names is load-bearing. */
    @Test
    fun `merge falls back to team names when the ids disagree`() {
        val merged = mergeLive(
            listOf(fixture("day-1", "Al Ahly", "Zamalek")),
            listOf(fixture("live-99", "Al-Ahly", "Zamalek").copy(homeScore = 1, awayScore = 0)),
        ).single()
        assertEquals(1, merged.homeScore)
    }

    @Test
    fun `merge leaves unrelated fixtures untouched`() {
        val merged = mergeLive(
            listOf(fixture("1", "Arsenal", "Chelsea")),
            listOf(fixture("2", "Al Ahly", "Zamalek").copy(homeScore = 3, awayScore = 0)),
        ).single()
        assertNull(merged.homeScore)
    }

    @Test
    fun `merge with no live data returns the fixtures unchanged`() {
        val fixtures = listOf(fixture("1", "A", "B"))
        assertEquals(fixtures, mergeLive(fixtures, emptyList()))
    }

    // ---- the poll window ----

    @Test
    fun `the in-play window opens at kickoff and closes well after full time`() {
        val kickoff = Instant.parse("2026-08-02T18:00:00Z")
        val match = fixture("1", "A", "B").copy(kickoffUtc = kickoff)
        assertFalse(match.isInPlayWindow(kickoff.minusSeconds(600)))
        assertTrue(match.isInPlayWindow(kickoff.plusSeconds(60)))
        // Extra time and a long stoppage still count.
        assertTrue(match.isInPlayWindow(kickoff.plusSeconds(120 * 60)))
        assertFalse(match.isInPlayWindow(kickoff.plusSeconds(180 * 60)))
    }

    @Test
    fun `a fixture with no kickoff is never in the poll window`() {
        assertFalse(fixture("1", "A", "B").copy(kickoffUtc = null).isInPlayWindow())
    }
}

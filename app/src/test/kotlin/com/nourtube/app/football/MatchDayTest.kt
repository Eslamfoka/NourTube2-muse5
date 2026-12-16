package com.nourtube.app.football

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * The v1.11.11 FotMob-shaped browsing: the date strip and the per-league grouping.
 *
 * Both are pure, which matters because the two things most likely to be quietly wrong are which
 * days the strip offers and how matches get bucketed — neither of which a screenshot would reveal.
 */
class MatchDayTest {

    private val today = LocalDate.of(2026, 8, 13)

    private fun match(
        id: String,
        league: String,
        leagueId: String? = null,
        kickoffMinutes: Long = 0,
        status: MatchStatus = MatchStatus.Scheduled,
        home: String = "Home $id",
    ) = FootballMatch(
        id = id,
        homeTeam = home,
        awayTeam = "Away $id",
        league = league,
        leagueId = leagueId,
        kickoffUtc = Instant.parse("2026-08-13T12:00:00Z").plusSeconds(kickoffMinutes * 60),
        broadcaster = "",
        homeBadgeUrl = null,
        awayBadgeUrl = null,
        status = status,
    )

    // --- the date strip ----------------------------------------------------------------------

    @Test
    fun `the strip names yesterday, today and tomorrow rather than dating them`() {
        val tabs = matchDayTabs(today)
        assertEquals("Yesterday", tabs.first { it.date == today.minusDays(1) }.label)
        assertEquals("Today", tabs.first { it.date == today }.label)
        assertEquals("Tomorrow", tabs.first { it.date == today.plusDays(1) }.label)
    }

    @Test
    fun `other days read as a short weekday date`() {
        val tabs = matchDayTabs(today)
        assertEquals("Sat 15 Aug", tabs.first { it.date == LocalDate.of(2026, 8, 15) }.label)
    }

    @Test
    fun `the strip spans the requested window, oldest first, with exactly one today`() {
        val tabs = matchDayTabs(today, back = 7, forward = 14)
        assertEquals(22, tabs.size)
        assertEquals(today.minusDays(7), tabs.first().date)
        assertEquals(today.plusDays(14), tabs.last().date)
        assertEquals(1, tabs.count { it.isToday })
        assertTrue(tabs.zipWithNext().all { (a, b) -> a.date.isBefore(b.date) })
    }

    // --- league grouping ---------------------------------------------------------------------

    @Test
    fun `matches are grouped into one section per league`() {
        val matches = listOf(
            match("a", "Egypt · Premier League"),
            match("b", "Egypt · Premier League"),
            match("c", "World · UEFA Europa League"),
        )
        val sections = groupByLeague(matches)
        assertEquals(2, sections.size)
        assertEquals(2, sections.first { it.league == "Egypt · Premier League" }.matches.size)
    }

    /** The user's own competitions come first — the point of following one. */
    @Test
    fun `followed competitions sort above everything else`() {
        val matches = listOf(
            match("early", "World · Friendlies", leagueId = "10", kickoffMinutes = 0),
            match("mine", "Egypt · Premier League", leagueId = "233", kickoffMinutes = 300),
        )
        val sections = groupByLeague(matches, followedCompetitions = setOf("233"))
        assertEquals("Egypt · Premier League", sections.first().league)
    }

    /** Then whatever is actually being played — what someone opening at 9pm is looking for. */
    @Test
    fun `a league with a live match outranks one that has not kicked off`() {
        val matches = listOf(
            match("later", "League B", leagueId = "2", kickoffMinutes = 10),
            match("live", "League A", leagueId = "1", kickoffMinutes = 600, status = MatchStatus.Live),
        )
        val sections = groupByLeague(matches)
        assertEquals("League A", sections.first().league)
    }

    @Test
    fun `remaining leagues sort by earliest kickoff`() {
        val matches = listOf(
            match("late", "League Late", leagueId = "2", kickoffMinutes = 600),
            match("early", "League Early", leagueId = "1", kickoffMinutes = 30),
        )
        assertEquals(
            listOf("League Early", "League Late"),
            groupByLeague(matches).map { it.league },
        )
    }

    @Test
    fun `matches inside a section are ordered by kickoff`() {
        val matches = listOf(
            match("c", "L", kickoffMinutes = 180),
            match("a", "L", kickoffMinutes = 0),
            match("b", "L", kickoffMinutes = 90),
        )
        assertEquals(listOf("a", "b", "c"), groupByLeague(matches).single().matches.map { it.id })
    }

    /** An unknown kick-off must not sort to the top and push real fixtures down. */
    @Test
    fun `matches with no kickoff time sort last within their league`() {
        val matches = listOf(
            match("timed", "L", kickoffMinutes = 60),
            match("untimed", "L").copy(kickoffUtc = null),
        )
        assertEquals(listOf("timed", "untimed"), groupByLeague(matches).single().matches.map { it.id })
    }

    @Test
    fun `grouping an empty list yields no sections`() {
        assertTrue(groupByLeague(emptyList()).isEmpty())
    }

    // --- the card label ----------------------------------------------------------------------

    @Test
    fun `a match with a score shows the score, not the kickoff time`() {
        val played = match("a", "L").copy(homeScore = 2, awayScore = 3)
        assertEquals("2 - 3", matchCardLabel(played, "21:00"))
    }

    /** null is "we don't know", not nil — a live match with no score yet keeps showing its time. */
    @Test
    fun `a match without a score shows the kickoff time`() {
        assertEquals("21:00", matchCardLabel(match("a", "L", status = MatchStatus.Live), "21:00"))
    }

    @Test
    fun `a nil-nil draw is shown as a score, not as a missing one`() {
        val goalless = match("a", "L").copy(homeScore = 0, awayScore = 0)
        assertEquals("0 - 0", matchCardLabel(goalless, "21:00"))
    }

    // --- team form ---------------------------------------------------------------------------

    @Test
    fun `team form reads wins, draws and losses from the right side of the scoreline`() {
        val teamId = "33"
        val matches = listOf(
            match("w", "L").copy(homeTeamId = teamId, awayTeamId = "9", homeScore = 3, awayScore = 0),
            match("l", "L").copy(homeTeamId = "9", awayTeamId = teamId, homeScore = 4, awayScore = 1),
            match("d", "L").copy(homeTeamId = teamId, awayTeamId = "9", homeScore = 2, awayScore = 2),
        )
        assertEquals(listOf('W', 'L', 'D'), teamForm(teamId, matches))
    }

    @Test
    fun `an away win counts as a win`() {
        val matches = listOf(
            match("x", "L").copy(homeTeamId = "9", awayTeamId = "33", homeScore = 0, awayScore = 2),
        )
        assertEquals(listOf('W'), teamForm("33", matches))
    }

    /** A fixture with no score contributes nothing rather than a guessed result. */
    @Test
    fun `unplayed fixtures and other teams' matches are skipped`() {
        val matches = listOf(
            match("unplayed", "L").copy(homeTeamId = "33", awayTeamId = "9"),
            match("other", "L").copy(homeTeamId = "1", awayTeamId = "2", homeScore = 1, awayScore = 0),
        )
        assertTrue(teamForm("33", matches).isEmpty())
    }
}

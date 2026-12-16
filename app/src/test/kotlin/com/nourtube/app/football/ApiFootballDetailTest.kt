package com.nourtube.app.football

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The v1.11.11 API-Football detail endpoints: standings, quota, and the plan-restriction trap.
 *
 * Fixtures below are the **real response shapes**, measured against the owner's key on 2026-08-13 —
 * including the restriction bodies, which is the part that would otherwise be invented and wrong.
 */
class ApiFootballDetailTest {

    // --- the plan trap -------------------------------------------------------------------------

    /**
     * The single most important behaviour here. API-Football answers a plan restriction with
     * **HTTP 200**, `results: 0` and an `errors` OBJECT. Nothing fails at the transport layer, the
     * list parses to empty, and the screen renders a blank section that looks like an app bug.
     *
     * This is the same class of trap as tikwm's `{"code":-1}` behind HTTP 200, which survived a
     * whole release.
     */
    @Test
    fun `a plan restriction is detected even though the response is HTTP 200`() {
        val json = """
            {"get":"fixtures","parameters":{"team":"33","last":"5"},
             "errors":{"plan":"Free plans do not have access to the Last parameter."},
             "results":0,"response":[]}
        """.trimIndent()
        assertEquals(
            "Free plans do not have access to the Last parameter.",
            parseApiFootballPlanError(json),
        )
        assertTrue(parseApiFootballFixtures(json).isEmpty())
    }

    @Test
    fun `the season restriction is detected`() {
        val json = """
            {"get":"standings","errors":{"plan":"Free plans do not have access to this season, try from 2022 to 2024."},
             "results":0,"response":[]}
        """.trimIndent()
        assertTrue(parseApiFootballPlanError(json)!!.contains("2022 to 2024"))
    }

    /**
     * On success `errors` is an ARRAY (`[]`), not an object. Reading it as one shape only is how a
     * detector like this quietly stops working — or worse, reports a restriction on every success.
     */
    @Test
    fun `a successful response reports no plan restriction`() {
        val json = """{"get":"fixtures","parameters":{"date":"2026-08-13"},"errors":[],"results":120,"response":[]}"""
        assertNull(parseApiFootballPlanError(json))
    }

    @Test
    fun `malformed bodies never throw`() {
        listOf("", "not json", "[]", "{}").forEach { assertNull(it, parseApiFootballPlanError(it)) }
    }

    // --- standings -----------------------------------------------------------------------------

    private val standingsJson = """
        {"get":"standings","errors":[],"results":1,
         "response":[{"league":{"id":233,"name":"Premier League","country":"Egypt","season":2023,
          "standings":[[
            {"rank":1,"team":{"id":1032,"name":"Al Ahly","logo":"https://media.api-sports.io/football/teams/1032.png"},
             "points":60,"all":{"played":30,"win":18,"draw":6,"lose":6,"goals":{"for":50,"against":25}}},
            {"rank":2,"team":{"id":1035,"name":"Zamalek","logo":"https://media.api-sports.io/football/teams/1035.png"},
             "points":55,"all":{"played":30,"win":16,"draw":7,"lose":7,"goals":{"for":40,"against":30}}}
          ]]}}]}
    """.trimIndent()

    @Test
    fun `standings rows are parsed in order with their stats`() {
        val rows = parseApiFootballStandings(standingsJson)
        assertEquals(2, rows.size)
        val top = rows.first()
        assertEquals(1, top.rank)
        assertEquals("Al Ahly", top.teamName)
        assertEquals("1032", top.teamId)
        assertEquals(60, top.points)
        assertEquals(30, top.played)
        assertEquals(25, top.goalDifference)
        assertTrue(top.logoUrl!!.endsWith("1032.png"))
    }

    /**
     * `standings` is an array OF arrays: a competition can have several tables (Champions League
     * groups, or a league split into championship and relegation rounds). All groups must survive —
     * flattening to only the first would silently hide most of a group stage.
     */
    @Test
    fun `every group of a multi-group competition is kept`() {
        val json = """
            {"response":[{"league":{"id":2,"name":"UEFA Champions League","country":"World","season":2023,
             "standings":[
               [{"rank":1,"team":{"id":1,"name":"Group A First","logo":""},"points":9,
                 "all":{"played":3,"win":3,"draw":0,"lose":0,"goals":{"for":7,"against":1}}}],
               [{"rank":1,"team":{"id":2,"name":"Group B First","logo":""},"points":7,
                 "all":{"played":3,"win":2,"draw":1,"lose":0,"goals":{"for":5,"against":2}}}]
             ]}}]}
        """.trimIndent()
        assertEquals(listOf("Group A First", "Group B First"), parseApiFootballStandings(json).map { it.teamName })
    }

    @Test
    fun `a restricted standings response parses to an empty table rather than throwing`() {
        val json = """{"errors":{"plan":"Free plans do not have access to this season."},"results":0,"response":[]}"""
        assertTrue(parseApiFootballStandings(json).isEmpty())
    }

    @Test
    fun `malformed standings never throw`() {
        listOf("", "{}", "not json", """{"response":"nope"}""").forEach {
            assertTrue(it, parseApiFootballStandings(it).isEmpty())
        }
    }

    // --- quota ---------------------------------------------------------------------------------

    /** The real `/status` shape, so the user can be told before the feature silently goes dark. */
    @Test
    fun `remaining quota is limit minus current`() {
        val json = """
            {"get":"status","errors":[],"results":0,
             "response":{"account":{"firstname":"Eslam"},
              "subscription":{"plan":"Free","active":true},
              "requests":{"current":42,"limit_day":100}}}
        """.trimIndent()
        assertEquals(58, parseApiFootballQuotaRemaining(json))
    }

    /** Never negative: an over-quota account must read as 0 left, not as a negative allowance. */
    @Test
    fun `an exhausted quota reads as zero, never negative`() {
        val json = """{"response":{"requests":{"current":140,"limit_day":100}}}"""
        assertEquals(0, parseApiFootballQuotaRemaining(json))
    }

    @Test
    fun `an unreadable status yields no quota rather than a wrong number`() {
        listOf("", "{}", "not json", """{"response":{}}""").forEach {
            assertNull(it, parseApiFootballQuotaRemaining(it))
        }
    }

    // --- fixture detail fields (v1.11.11) ------------------------------------------------------

    /**
     * The detail fields the match screen and the team page are addressed by. Team **ids** matter
     * most: head-to-head and the team page are keyed on them, and names differ between competitions
     * ("Al Ahly" / "Al Ahly SC") often enough that name matching would open the wrong team.
     */
    @Test
    fun `fixtures carry team ids, season, round and venue`() {
        val json = """
            {"response":[{"fixture":{"id":1493940,"date":"2026-08-13T18:00:00+00:00",
               "status":{"short":"NS","elapsed":null},
               "venue":{"id":1,"name":"Al-Awwal Park","city":"Riyadh"}},
              "league":{"id":307,"name":"Pro League","country":"Saudi-Arabia","season":2026,
               "round":"Regular Season - 1","logo":"https://media.api-sports.io/football/leagues/307.png"},
              "teams":{"home":{"id":2932,"name":"Al Diriyah","logo":"h.png"},
                       "away":{"id":2934,"name":"Al Ahli","logo":"a.png"}},
              "goals":{"home":null,"away":null}}]}
        """.trimIndent()
        val match = parseApiFootballFixtures(json).single()
        assertEquals("2932", match.homeTeamId)
        assertEquals("2934", match.awayTeamId)
        assertEquals(2026, match.season)
        assertEquals("Regular Season - 1", match.round)
        assertEquals("Al-Awwal Park, Riyadh", match.venue)
        assertEquals("Saudi-Arabia · Pro League", match.league)
        assertTrue(match.leagueLogoUrl!!.endsWith("307.png"))
        // Not started, so no score -- null, never 0.
        assertNull(match.homeScore)
        assertEquals(MatchStatus.Scheduled, match.status)
    }

    /** A fixture with no venue object must still parse -- most lower-league fixtures have none. */
    @Test
    fun `a fixture without a venue parses with an empty venue`() {
        val json = """
            {"response":[{"fixture":{"id":1,"date":"2026-08-13T18:00:00+00:00","status":{"short":"FT"}},
              "league":{"id":1,"name":"L","country":"C","season":2026},
              "teams":{"home":{"id":1,"name":"H"},"away":{"id":2,"name":"A"}},
              "goals":{"home":2,"away":1}}]}
        """.trimIndent()
        val match = parseApiFootballFixtures(json).single()
        assertEquals("", match.venue)
        assertEquals(MatchStatus.Finished, match.status)
        assertEquals(2, match.homeScore)
    }
}

package com.nourtube.app.football

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Instant

/**
 * api-sports.io's football API (v3) — the fallback provider, built after TheSportsDB's free tier
 * measured at three fixtures a day worldwide.
 *
 * Trade-off versus TheSportsDB, so a future session doesn't have to rediscover it: API-Football
 * covers the Egyptian Premier League and returns a full day's fixtures in ONE request, but its free
 * tier allows only **100 requests per day** — and because the key ships inside a sideloaded APK,
 * that ceiling is shared by every install. Fine for the owner's personal build; not viable for the
 * shared one without a paid plan.
 *
 * Auth is the `x-apisports-key` header. A missing key returns HTTP 403 with
 * `{"errors":{"token":"Missing application key…"}}` — verified against the live host.
 */
const val API_FOOTBALL_HOST = "https://v3.football.api-sports.io"

private val apiFootballJson = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * Parses `/fixtures` (and `/fixtures?live=all`, which has the identical shape).
 *
 * Pure, so the whole provider can be tested without a key — which matters here more than usual,
 * because there IS no key to test with yet.
 */
fun parseApiFootballFixtures(json: String): List<FootballMatch> {
    val root = runCatching { apiFootballJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return emptyList()
    val response = root["response"] as? JsonArray ?: return emptyList()
    return response.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val fixture = obj["fixture"] as? JsonObject
        val teams = obj["teams"] as? JsonObject
        val home = (teams?.get("home") as? JsonObject)?.str("name").orEmpty()
        val away = (teams?.get("away") as? JsonObject)?.str("name").orEmpty()
        if (home.isBlank() || away.isBlank()) return@mapNotNull null

        val league = obj["league"] as? JsonObject
        val goals = obj["goals"] as? JsonObject
        val status = fixture?.get("status") as? JsonObject
        val elapsed = status?.int("elapsed")

        FootballMatch(
            id = fixture?.int("id")?.toString() ?: "$home-$away",
            homeTeam = home,
            awayTeam = away,
            // "Egypt · Premier League" reads better than the bare "Premier League" the API returns,
            // and disambiguates the dozen leagues that share a name across countries.
            league = listOfNotNull(
                league?.str("country")?.takeIf { it.isNotBlank() },
                league?.str("name")?.takeIf { it.isNotBlank() },
            ).joinToString(" · "),
            leagueId = league?.int("id")?.toString(),
            kickoffUtc = fixture?.str("date")?.takeIf { it.isNotBlank() }
                ?.let { runCatching { Instant.parse(it) }.getOrNull() ?: parseOffsetDate(it) },
            broadcaster = "", // API-Football carries no TV station on the free plan.
            homeBadgeUrl = (teams?.get("home") as? JsonObject)?.str("logo")?.takeIf { it.isNotBlank() },
            awayBadgeUrl = (teams?.get("away") as? JsonObject)?.str("logo")?.takeIf { it.isNotBlank() },
            status = apiFootballStatus(status?.str("short").orEmpty()),
            homeScore = goals?.int("home"),
            awayScore = goals?.int("away"),
            minute = elapsed?.toString(),
            homeTeamId = (teams?.get("home") as? JsonObject)?.int("id")?.toString(),
            awayTeamId = (teams?.get("away") as? JsonObject)?.int("id")?.toString(),
            season = league?.int("season"),
            round = league?.str("round").orEmpty(),
            // "Al-Awwal Park, Riyadh" -- the venue object splits name and city, and the pair is what
            // reads like an address on the detail screen.
            venue = ((fixture?.get("venue") as? JsonObject)?.let { venue ->
                listOfNotNull(
                    venue.str("name").takeIf { it.isNotBlank() },
                    venue.str("city").takeIf { it.isNotBlank() },
                ).joinToString(", ")
            }).orEmpty(),
            leagueLogoUrl = league?.str("logo")?.takeIf { it.isNotBlank() },
        )
    }
}

/**
 * One row of a league table (v1.11.11) — the FotMob-style standings block on the match and team
 * screens.
 */
data class StandingRow(
    val rank: Int,
    val teamId: String,
    val teamName: String,
    val logoUrl: String?,
    val played: Int,
    val win: Int,
    val draw: Int,
    val lose: Int,
    val goalsFor: Int,
    val goalsAgainst: Int,
    val points: Int,
) {
    val goalDifference: Int get() = goalsFor - goalsAgainst
}

/**
 * Parses `/standings`.
 *
 * The response nests a **list of groups** inside each league (`response[0].league.standings` is an
 * array of arrays), because a competition can have several tables — Champions League groups, or a
 * league split into championship and relegation rounds. All groups are flattened into one ordered
 * list: for a plain domestic league that is exactly the table, and for a grouped competition it is
 * every group one after another, which is still the right order to render.
 */
fun parseApiFootballStandings(json: String): List<StandingRow> {
    val root = runCatching { apiFootballJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return emptyList()
    val response = root["response"] as? JsonArray ?: return emptyList()
    return response.flatMap { leagueEntry ->
        val league = (leagueEntry as? JsonObject)?.get("league") as? JsonObject ?: return@flatMap emptyList()
        val groups = league["standings"] as? JsonArray ?: return@flatMap emptyList()
        groups.flatMap { group ->
            (group as? JsonArray).orEmptyArray().mapNotNull { row ->
                val obj = row as? JsonObject ?: return@mapNotNull null
                val team = obj["team"] as? JsonObject ?: return@mapNotNull null
                val all = obj["all"] as? JsonObject
                val goals = all?.get("goals") as? JsonObject
                StandingRow(
                    rank = obj.int("rank") ?: return@mapNotNull null,
                    teamId = team.int("id")?.toString().orEmpty(),
                    teamName = team.str("name").ifBlank { return@mapNotNull null },
                    logoUrl = team.str("logo").takeIf { it.isNotBlank() },
                    played = all?.int("played") ?: 0,
                    win = all?.int("win") ?: 0,
                    draw = all?.int("draw") ?: 0,
                    lose = all?.int("lose") ?: 0,
                    goalsFor = goals?.int("for") ?: 0,
                    goalsAgainst = goals?.int("against") ?: 0,
                    points = obj.int("points") ?: 0,
                )
            }
        }
    }
}

/**
 * The plan restriction API-Football reports, or null when the response is unrestricted.
 *
 * **This is the trap that makes API-Football's free tier look broken rather than limited**, and it
 * is the same shape as the tikwm lesson: the request returns **HTTP 200** with
 * `{"errors":{"plan":"Free plans do not have access to..."},"results":0}`. Nothing fails at the
 * transport layer, the parser sees an empty list, and the screen renders a blank section that looks
 * like a bug.
 *
 * Measured on the owner's key, 2026-08-13:
 *
 * | request | free plan |
 * |---|---|
 * | `fixtures?date=` | works, current season — this is the whole match list |
 * | `fixtures/headtohead?h2h=A-B` (no `last`) | works, 35 results |
 * | `last=` / `next=` parameters | refused |
 * | `standings` / `fixtures?team=` outside seasons 2022–2024 | refused |
 *
 * `errors` is an ARRAY (`[]`) when there is nothing wrong and an OBJECT when there is, so both
 * shapes must be tolerated — reading it as one or the other is how this gets missed.
 */
fun parseApiFootballPlanError(json: String): String? {
    val root = runCatching { apiFootballJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
    val errors = root["errors"] as? JsonObject ?: return null
    val plan = (errors["plan"] as? JsonPrimitive)?.contentOrNull
    return plan?.takeIf { it.isNotBlank() }
}

/**
 * Remaining requests on the day, from `/status`.
 *
 * Worth surfacing because the free plan's ceiling is 100/day and the user has no other way to see
 * how close they are — an app that simply stops returning fixtures at request 101, with no
 * explanation, is the kind of silent failure this codebase keeps having to fix.
 */
fun parseApiFootballQuotaRemaining(json: String): Int? {
    val root = runCatching { apiFootballJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
    val requests = ((root["response"] as? JsonObject)?.get("requests") as? JsonObject) ?: return null
    val current = requests.int("current") ?: return null
    val limit = requests.int("limit_day") ?: return null
    return (limit - current).coerceAtLeast(0)
}

private fun JsonArray?.orEmptyArray(): List<kotlinx.serialization.json.JsonElement> = this ?: emptyList()

/** Dates arrive as ISO-8601 with an offset ("2026-08-01T18:00:00+00:00"), which [Instant] rejects. */
private fun parseOffsetDate(value: String): Instant? =
    runCatching { java.time.OffsetDateTime.parse(value).toInstant() }.getOrNull()

/**
 * API-Football's `status.short` codes. Documented and stable, unlike TheSportsDB's free-text status,
 * so this is an exhaustive map rather than the heuristics [parseStatus] needs.
 *
 * NS not started · 1H/2H/ET/BT/P/LIVE in play · HT half time · FT/AET/PEN finished ·
 * PST postponed · CANC cancelled · ABD abandoned · SUSP/INT interrupted · TBD unscheduled.
 */
internal fun apiFootballStatus(short: String): MatchStatus = when (short.uppercase()) {
    "1H", "2H", "ET", "BT", "P", "LIVE" -> MatchStatus.Live
    "HT" -> MatchStatus.HalfTime
    "FT", "AET", "PEN" -> MatchStatus.Finished
    "PST", "CANC", "ABD", "SUSP", "INT" -> MatchStatus.Postponed
    else -> MatchStatus.Scheduled
}

private fun JsonObject.str(key: String): String = when (val v = this[key]) {
    is JsonPrimitive -> v.contentOrNull.orEmpty()
    is JsonNull, null -> ""
    else -> ""
}

/** Null-safe int read: API-Football uses `null` for "no score yet", which must stay null, not 0. */
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

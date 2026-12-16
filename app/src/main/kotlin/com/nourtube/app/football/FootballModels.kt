package com.nourtube.app.football

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Where a match is in its life. Drives the Live / Today / Upcoming split and the card's badge. */
enum class MatchStatus { Scheduled, Live, HalfTime, Finished, Postponed }

/**
 * One football fixture, with a score when there is one.
 *
 * [homeScore]/[awayScore] are null until a score exists — null is "we don't know", 0 is "nil", and
 * conflating them would put "0-0" on every unplayed fixture. Same for [minute]: null means the feed
 * gave no clock, not minute zero.
 */
data class FootballMatch(
    val id: String,
    val homeTeam: String,
    val awayTeam: String,
    val league: String,
    /**
     * The provider's numeric league id, when it has one. API-Football names leagues by country
     * ("Premier League" + country "Egypt"), so its *name* can't be matched against a fixed list —
     * the id is the only stable handle. Null for TheSportsDB, which is matched by name.
     */
    val leagueId: String? = null,
    /** Kick-off in UTC, or null when the feed omits a time (some fixtures only carry a date). */
    val kickoffUtc: Instant?,
    val broadcaster: String,
    val homeBadgeUrl: String?,
    val awayBadgeUrl: String?,
    val status: MatchStatus = MatchStatus.Scheduled,
    val homeScore: Int? = null,
    val awayScore: Int? = null,
    /** Match clock as the feed words it ("62", "HT"), or null. */
    val minute: String? = null,
    /**
     * v1.11.11 detail fields, every one defaulted so TheSportsDB (which supplies none of them) and
     * every existing caller and test keep compiling and behaving unchanged.
     *
     * The team ids are the load-bearing ones: head-to-head and the team page are addressed by id,
     * not by name, and team names differ between competitions ("Al Ahly" / "Al Ahly SC") often
     * enough that name matching would silently open the wrong team's page.
     */
    val homeTeamId: String? = null,
    val awayTeamId: String? = null,
    /** Competition season (the year API-Football keys standings by), when known. */
    val season: Int? = null,
    /** "Round 1", "Group A - 3", etc., as the provider words it. */
    val round: String = "",
    /** Stadium, and city when the feed gives one -- "Al-Awwal Park, Riyadh". */
    val venue: String = "",
    /** League/competition logo, for the grouped-by-league headers. */
    val leagueLogoUrl: String? = null,
) {
    val hasScore: Boolean get() = homeScore != null && awayScore != null

    /** Local kick-off as "HH:mm", or "" when the feed gave no time. */
    fun kickoffLabel(zone: ZoneId = ZoneId.systemDefault()): String =
        kickoffUtc?.atZone(zone)?.format(HHMM).orEmpty()

    fun localDate(zone: ZoneId = ZoneId.systemDefault()): LocalDate? =
        kickoffUtc?.atZone(zone)?.toLocalDate()

    /**
     * The window a live-score poll is worth running in: from kick-off until well past a normal
     * finish, so extra time and stoppages are covered without polling around the clock.
     */
    fun isInPlayWindow(now: Instant = Instant.now()): Boolean {
        val kickoff = kickoffUtc ?: return false
        return now.isAfter(kickoff.minusSeconds(60)) &&
            now.isBefore(kickoff.plusSeconds(IN_PLAY_WINDOW_SECONDS))
    }

    private companion object {
        val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        /** 2.5 hours: 90 minutes + half time + stoppage + extra time, with room to spare. */
        const val IN_PLAY_WINDOW_SECONDS = 150L * 60
    }
}

private val footballJson = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * Parses TheSportsDB's `{"events":[...]}` day feed. Pure and unit-tested — the network half lives in
 * [FootballRepository] so the parsing can be tested without one.
 *
 * Free-tier day feeds carry `intHomeScore`/`intAwayScore` for matches that have FINISHED; live
 * in-play scores need the premium livescore endpoint (see [parseLiveScores]). A finished match with
 * scores present is still worth rendering with its result, which is why this reads them at all.
 */
fun parseFixtures(json: String): List<FootballMatch> {
    val root = runCatching { footballJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return emptyList()
    val events = root["events"] as? JsonArray ?: return emptyList()
    return events.mapNotNull { element -> (element as? JsonObject)?.toMatch() }
}

/**
 * Parses the premium livescore feed. TheSportsDB has shipped this under more than one envelope key
 * over the years, so accept whichever of them is present rather than pinning one and silently
 * rendering nothing the day it changes.
 */
fun parseLiveScores(json: String): List<FootballMatch> {
    val root = runCatching { footballJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return emptyList()
    val events = (root["events"] ?: root["livescore"] ?: root["Events"]) as? JsonArray ?: return emptyList()
    return events.mapNotNull { element -> (element as? JsonObject)?.toMatch() }
}

private fun JsonObject.toMatch(): FootballMatch? {
    val home = str("strHomeTeam")
    val away = str("strAwayTeam")
    if (home.isBlank() || away.isBlank()) return null
    val progress = str("strProgress").ifBlank { str("strEventTime") }
    return FootballMatch(
        id = str("idEvent").ifBlank { "$home-$away-${str("dateEvent")}" },
        homeTeam = home,
        awayTeam = away,
        league = str("strLeague"),
        kickoffUtc = parseKickoff(str("dateEvent"), str("strTime")),
        broadcaster = str("strTVStation"),
        homeBadgeUrl = str("strHomeTeamBadge").takeIf { it.isNotBlank() },
        awayBadgeUrl = str("strAwayTeamBadge").takeIf { it.isNotBlank() },
        status = parseStatus(str("strStatus"), progress),
        homeScore = str("intHomeScore").toIntOrNull(),
        awayScore = str("intAwayScore").toIntOrNull(),
        minute = progress.takeIf { it.isNotBlank() },
    )
}

/**
 * TheSportsDB gives the date and the time separately, and the time in UTC. Either can be missing or
 * malformed, in which case the fixture still renders — just without a clock.
 */
internal fun parseKickoff(dateEvent: String, strTime: String): Instant? {
    if (dateEvent.isBlank()) return null
    val date = runCatching { LocalDate.parse(dateEvent) }.getOrNull() ?: return null
    val time = strTime.take(8).takeIf { it.length >= 5 } ?: return date.atStartOfDay(ZoneOffset.UTC).toInstant()
    val parsed = runCatching { java.time.LocalTime.parse(if (time.length == 5) "$time:00" else time) }.getOrNull()
        ?: return date.atStartOfDay(ZoneOffset.UTC).toInstant()
    return LocalDateTime.of(date, parsed).toInstant(ZoneOffset.UTC)
}

/**
 * Maps the feed's free-text status onto [MatchStatus]. `strStatus` is inconsistent across
 * competitions ("Match Finished", "FT", "1H", a bare minute number), so this reads both it and the
 * progress field, and treats a bare number as "playing" — that IS the match clock.
 */
internal fun parseStatus(strStatus: String, progress: String): MatchStatus {
    val status = strStatus.trim().lowercase()
    val clock = progress.trim().lowercase()
    return when {
        status.startsWith("post") -> MatchStatus.Postponed
        status == "ht" || clock == "ht" || status.contains("half") -> MatchStatus.HalfTime
        status == "ft" || status == "aet" || status.contains("finish") || status.contains("ended") ->
            MatchStatus.Finished
        status.isNotBlank() && status != "ns" && status != "not started" -> MatchStatus.Live
        // A clock like "62", "62'" or "90+3" is the match running. Read the LEADING digits: a
        // trailing trim can't handle stoppage time, and "90+3" reading as "not started" would have
        // shown every tense final minute as an unplayed fixture.
        clock.isNotBlank() && clock.takeWhile { it.isDigit() }.toIntOrNull() != null -> MatchStatus.Live
        else -> MatchStatus.Scheduled
    }
}

private fun JsonObject.str(key: String): String = when (val v = this[key]) {
    is JsonPrimitive -> v.contentOrNull.orEmpty()
    is JsonNull, null -> ""
    else -> ""
}

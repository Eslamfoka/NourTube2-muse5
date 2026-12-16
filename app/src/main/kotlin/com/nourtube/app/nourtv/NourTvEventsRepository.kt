package com.nourtube.app.nourtv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/** A Yacine-style "LIVE EVENT" match card. */
data class NourTvEvent(
    val id: String,
    val homeTeam: String,
    val awayTeam: String,
    val league: String,
    /** Local kickoff label ("20:00") or "" if unknown. */
    val timeLabel: String,
    /** Broadcaster (e.g. "beIN SPORTS 1") if the schedule lists one, else "". */
    val broadcaster: String,
    val homeBadgeUrl: String?,
    val awayBadgeUrl: String?,
)

/** LIVE EVENT tab state. */
sealed interface NourTvEventsState {
    data object Loading : NourTvEventsState
    data object Empty : NourTvEventsState
    data class Content(val events: List<NourTvEvent>) : NourTvEventsState
}

/**
 * Round 17 LIVE EVENT: today's football fixtures from TheSportsDB's FREE tier (test key "3", the
 * publicly documented no-signup key). This is a legitimate free schedule API — it lists WHAT is on
 * and WHERE (broadcaster), not any stream. Tapping a match just searches the user's channels for
 * that broadcaster; it never sources a stream itself. Degrades to an empty state on any failure
 * (the key is rate-limited and the free tier can be flaky — honest, not fake).
 */
@Singleton
class NourTvEventsRepository @Inject constructor() {

    suspend fun todayFootball(): List<NourTvEvent> = withContext(Dispatchers.IO) {
        val day = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
        val url = "https://www.thesportsdb.com/api/v1/json/3/eventsday.php?d=$day&s=Soccer"
        val body = get(url) ?: return@withContext emptyList()
        parseSportsDbEvents(body)
    }

    private fun get(url: String): String? {
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        connection.apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        return try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}

private val eventsJson = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * Parses TheSportsDB's `{"events":[{...}]}` day feed into [NourTvEvent]s. Pure + unit-tested.
 * Fields: strHomeTeam/strAwayTeam, strLeague, strTime (UTC "HH:mm:ss"), strTVStation,
 * strHomeTeamBadge/strAwayTeamBadge. A null "events" (no games that day) → empty list.
 */
fun parseSportsDbEvents(json: String): List<NourTvEvent> {
    val root = runCatching { eventsJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return emptyList()
    val events = root["events"] as? JsonArray ?: return emptyList()
    return events.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val home = obj.str("strHomeTeam")
        val away = obj.str("strAwayTeam")
        if (home.isBlank() || away.isBlank()) return@mapNotNull null
        NourTvEvent(
            id = obj.str("idEvent").ifBlank { "$home-$away" },
            homeTeam = home,
            awayTeam = away,
            league = obj.str("strLeague"),
            timeLabel = obj.str("strTime").take(5), // "HH:mm:ss" -> "HH:mm"
            broadcaster = obj.str("strTVStation"),
            homeBadgeUrl = obj.str("strHomeTeamBadge").takeIf { it.isNotBlank() },
            awayBadgeUrl = obj.str("strAwayTeamBadge").takeIf { it.isNotBlank() },
        )
    }
}

private fun JsonObject.str(key: String): String = when (val v = this[key]) {
    is JsonPrimitive -> v.contentOrNull.orEmpty()
    is JsonNull, null -> ""
    else -> ""
}

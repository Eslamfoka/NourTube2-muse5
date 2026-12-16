package com.nourtube.desktop

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.common.AppError
import com.nourtube.app.football.ChannelCandidate
import com.nourtube.app.football.ChannelSuggestion
import com.nourtube.app.football.FootballMatch
import com.nourtube.app.football.API_FOOTBALL_HOST
import com.nourtube.app.football.findMatchChannels
import com.nourtube.app.football.parseApiFootballFixtures
import com.nourtube.app.football.parseApiFootballPlanError
import com.nourtube.app.football.parseApiFootballQuotaRemaining
import com.nourtube.app.football.parseFixtures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** Which service the desktop asks for fixtures. */
enum class DesktopFootballProvider { ApiFootball, SportsDb }

/**
 * Football fixtures on the desktop.
 *
 * The **parsing** is the phone's, compiled from its source: `parseApiFootballFixtures`,
 * `parseFixtures`, and — crucially — `parseApiFootballPlanError`. Only the HTTP around it is
 * written here, because the phone's `FootballRepository` needs a `Context` for its preferences.
 *
 * ## The key is not bundled here, on purpose
 *
 * The phone bundles an API-Football key gated to owner builds. It allows **100 requests a day**. A
 * desktop shipping the same key would compete with the phone for that one allowance, and the loser
 * of that race just sees no fixtures. So the desktop starts on TheSportsDB's free key and takes an
 * API-Football key from Settings if the owner wants the better data on this machine.
 *
 * ## The HTTP-200 trap, guarded
 *
 * API-Football's free plan reports plan restrictions **with HTTP 200 and an empty result** — which
 * is why [parseApiFootballPlanError] exists on the phone and why it is consulted here before an
 * empty list is reported as "no matches today". Without that check, a blocked request and a quiet
 * Tuesday are indistinguishable.
 */
class DesktopFootball(private val apiFootballKey: () -> String?) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    val provider: DesktopFootballProvider
        get() = if (!apiFootballKey().isNullOrBlank()) {
            DesktopFootballProvider.ApiFootball
        } else {
            DesktopFootballProvider.SportsDb
        }

    /** Fixtures for [date]. */
    suspend fun fixturesOn(date: LocalDate): AppResult<List<FootballMatch>> = withContext(Dispatchers.IO) {
        val day = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
        when (provider) {
            DesktopFootballProvider.ApiFootball -> {
                // One request returns the whole day worldwide, which is what makes a 100/day
                // allowance workable at all.
                val body = get("$API_FOOTBALL_HOST/fixtures?date=$day", apiFootballKey = apiFootballKey())
                    ?: return@withContext AppResult.Failure(
                        AppError("Couldn't reach API-Football. Check the connection, or the key in Settings."),
                    )
                parseApiFootballPlanError(body)?.let { planError ->
                    // An HTTP 200 that is actually a refusal. Saying so beats "no matches today".
                    return@withContext AppResult.Failure(
                        AppError("API-Football refused this request: $planError"),
                    )
                }
                AppResult.Success(parseApiFootballFixtures(body))
            }
            DesktopFootballProvider.SportsDb -> {
                val body = get("https://www.thesportsdb.com/api/v1/json/$SPORTSDB_FREE_KEY/eventsday.php?d=$day&s=Soccer")
                    ?: return@withContext AppResult.Failure(AppError("Couldn't reach TheSportsDB."))
                AppResult.Success(parseFixtures(body))
            }
        }
    }

    /** How many API-Football requests today's allowance has left, or null when not applicable. */
    suspend fun quotaRemaining(): Int? = withContext(Dispatchers.IO) {
        if (provider != DesktopFootballProvider.ApiFootball) return@withContext null
        val body = get("$API_FOOTBALL_HOST/status", apiFootballKey = apiFootballKey()) ?: return@withContext null
        parseApiFootballQuotaRemaining(body)
    }

    private fun get(url: String, apiFootballKey: String? = null): String? = runCatching {
        val builder = Request.Builder().url(url)
        if (!apiFootballKey.isNullOrBlank()) builder.addHeader("x-apisports-key", apiFootballKey)
        http.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    }.getOrNull()

    companion object {
        /** TheSportsDB's public test key, the same one the phone falls back to. */
        const val SPORTSDB_FREE_KEY = "3"
    }
}

/**
 * Live TV channels likely to be showing [match], best first.
 *
 * The matcher is the phone's `findMatchChannels`, unchanged — it takes plain [ChannelCandidate]s,
 * which the desktop's own [IptvChannel] list maps straight onto. This is the half of the football
 * feature the owner called the real value, and it works here because the desktop has the same
 * Xtream channel list the phone does.
 */
fun suggestChannelsFor(match: FootballMatch, channels: List<IptvChannel>): List<ChannelSuggestion> =
    findMatchChannels(
        match = match,
        channels = channels.map { ChannelCandidate(streamId = it.streamId, name = it.name) },
    )

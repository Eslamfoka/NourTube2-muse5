package com.nourtube.app.football

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * How long a day's fixture list is reused before refetching. Fixtures barely move, and every call
 * spends the shared key's quota — see [FootballRepository]'s note on that.
 */
private const val FIXTURES_TTL_MS = 30L * 60 * 1000

/**
 * A **finished** day never changes, so its fixtures are cached for a week rather than 30 minutes.
 *
 * This matters directly to the 100-requests-a-day ceiling: browsing back through the date strip is
 * the single easiest way to spend the quota on data that cannot possibly have moved.
 */
private const val PAST_FIXTURES_TTL_MS = 7L * 24 * 60 * 60 * 1000

/**
 * Standings and head-to-head change at most once a matchday, so they are cached for six hours.
 * Both are per-league / per-pair requests, i.e. exactly the kind that multiplies fastest.
 */
private const val DETAIL_TTL_MS = 6L * 60 * 60 * 1000

/** Live scores are the one thing that must be fresh; this is the floor between two live fetches. */
private const val LIVE_TTL_MS = 25L * 1000

/**
 * Football fixtures and live scores from TheSportsDB.
 *
 * **Two tiers, deliberately separated.** Fixtures come from the free `eventsday` feed and work for
 * everyone. Live in-play scores are a PREMIUM endpoint: without a Patreon key [liveScores] returns
 * empty and every screen simply shows no score, rather than showing a wrong one or an error. That's
 * why [hasLiveScoreKey] exists — the UI asks before promising the user anything.
 *
 * **Quota is shared, not per-user.** The key is baked into a sideloaded APK, so every install draws
 * on the same allowance. Hence the caches above and the rule that live polling only ever runs for
 * matches actually in their play window ([FootballMatch.isInPlayWindow]) — never a background sweep
 * of every fixture on earth.
 */
@Singleton
class FootballRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val keyStore: FootballKeyStore,
) {
    private val fixturesCache = mutableMapOf<String, CacheEntry<List<FootballMatch>>>()
    private var liveCache: CacheEntry<List<FootballMatch>>? = null

    private data class CacheEntry<T>(val value: T, val fetchedAtMs: Long) {
        fun isFresh(ttlMs: Long) = System.currentTimeMillis() - fetchedAtMs < ttlMs
    }

    /**
     * Whether live scores are available at all — the UI hides the score slot when false.
     *
     * True for API-Football as soon as a key exists (live scores are on its free plan); for
     * TheSportsDB only with a premium key, since its livescore endpoint is paid.
     */
    fun hasLiveScoreKey(): Boolean = when (keyStore.provider()) {
        FootballProvider.ApiFootball -> keyStore.apiFootballKey.isNotBlank()
        FootballProvider.SportsDb -> keyStore.key.isNotBlank()
    }

    /**
     * Fixtures for [date], from whichever provider is configured.
     *
     * The TTL depends on whether the day can still change: a day in the past is settled, so it is
     * held for a week. On a 100-request-a-day plan, re-fetching yesterday every half hour while the
     * user scrolls the date strip is the fastest way to run out for no information at all.
     */
    suspend fun fixturesOn(date: LocalDate): List<FootballMatch> = withContext(Dispatchers.IO) {
        val day = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
        val ttl = if (date.isBefore(LocalDate.now())) PAST_FIXTURES_TTL_MS else FIXTURES_TTL_MS
        fixturesCache[day]?.takeIf { it.isFresh(ttl) }?.let { return@withContext it.value }
        val parsed = when (keyStore.provider()) {
            FootballProvider.ApiFootball -> {
                // One request returns the whole day worldwide — which is what makes a 100/day
                // allowance workable at all.
                val body = get(
                    "$API_FOOTBALL_HOST/fixtures?date=$day",
                    apiFootballKey = keyStore.apiFootballKey,
                ) ?: return@withContext fixturesCache[day]?.value.orEmpty()
                parseApiFootballFixtures(body)
            }
            FootballProvider.SportsDb -> {
                val key = keyStore.effectiveKey()
                val body = get("https://www.thesportsdb.com/api/v1/json/$key/eventsday.php?d=$day&s=Soccer")
                    ?: return@withContext fixturesCache[day]?.value.orEmpty() // keep stale over empty
                parseFixtures(body)
            }
        }
        fixturesCache[day] = CacheEntry(parsed, System.currentTimeMillis())
        parsed
    }

    /**
     * Live in-play scores, or empty when there is no premium key.
     *
     * Returns empty rather than throwing on a free key so callers need no special case: no key
     * means no live matches, which renders as "no scores yet" — honest, and identical to a quiet
     * afternoon with nothing being played.
     */
    suspend fun liveScores(): List<FootballMatch> = withContext(Dispatchers.IO) {
        if (!hasLiveScoreKey()) return@withContext emptyList()
        liveCache?.takeIf { it.isFresh(LIVE_TTL_MS) }?.let { return@withContext it.value }
        val parsed = when (keyStore.provider()) {
            FootballProvider.ApiFootball -> {
                val body = get("$API_FOOTBALL_HOST/fixtures?live=all", apiFootballKey = keyStore.apiFootballKey)
                    ?: return@withContext liveCache?.value.orEmpty()
                parseApiFootballFixtures(body)
            }
            FootballProvider.SportsDb -> {
                val key = keyStore.key
                val body = get("https://www.thesportsdb.com/api/v2/json/livescore/soccer", apiKeyHeader = key)
                    ?: get("https://www.thesportsdb.com/api/v1/json/$key/livescore.php?s=Soccer")
                    ?: return@withContext liveCache?.value.orEmpty()
                parseLiveScores(body)
            }
        }
        liveCache = CacheEntry(parsed, System.currentTimeMillis())
        parsed
    }

    /**
     * ⚠️ **UNUSED since v1.11.11, and expensive — do not call this without reading this note.**
     *
     * It fetches `days + 1` separate days, i.e. **eight API requests** at the default, out of a free
     * plan's **100 per day**. Four refreshes would spend a third of the daily allowance on days
     * nobody is looking at. The screen now fetches only the day the user selected
     * ([fixturesOn]), which is both what the date strip needs and what keeps the quota alive.
     *
     * Kept because the follow-filtering shape it returns is still the clearest expression of
     * "followed versus everything", and a future paid plan would make it viable again.
     *
     * ---
     *
     * Today's and the next [days] days of fixtures, merged with any live score we hold.
     *
     * Returns BOTH the followed subset and the raw total. The caller needs the total to tell two
     * very different situations apart: "the feed gave us plenty and none of it is yours" versus
     * "the feed gave us almost nothing" — which on the free key is the normal case, and blaming the
     * user's follow list for it would send them hunting a setting that isn't the problem.
     *
     * **Measured, not assumed (v1.9.7):** the free key returns exactly THREE events per day from
     * `eventsday`, and one per league from `eventsnextleague` — verified across seven consecutive
     * days. The schedule is effectively unusable without a premium key, not just the live scores.
     */
    suspend fun upcoming(days: Int, follow: FootballFollowStore): FixtureResult {
        val teams = follow.followedTeams
        val competitions = follow.followedCompetitions
        val today = LocalDate.now()
        val all = (0..days).flatMap { offset -> fixturesOn(today.plusDays(offset.toLong())) }
        val merged = mergeLive(all, liveScores()).sortedBy { it.kickoffUtc ?: Instant.MAX }
        return FixtureResult(
            followed = merged.filter {
                matchesFollow(it.homeTeam, it.awayTeam, it.league, teams, competitions, it.leagueId)
            },
            all = merged,
        )
    }

    /** [followed] is what the user asked to see; [all] is everything the feed actually returned. */
    data class FixtureResult(val followed: List<FootballMatch>, val all: List<FootballMatch>)

    // ---- match / team detail (v1.11.11) --------------------------------------------------------
    //
    // Every one of these is an extra request against a 100/day ceiling, so all three are cached for
    // [DETAIL_TTL_MS] and all three return EMPTY rather than throwing: a detail screen that shows a
    // score and no table is useful, one that shows an error instead of the score is not.

    private val standingsCache = mutableMapOf<String, CacheEntry<Detail<List<StandingRow>>>>()
    private val h2hCache = mutableMapOf<String, CacheEntry<Detail<List<FootballMatch>>>>()
    private val teamFixturesCache = mutableMapOf<String, CacheEntry<Detail<List<FootballMatch>>>>()

    /**
     * A detail payload plus, when the API refused it, **why**.
     *
     * [planNote] exists because API-Football answers a plan restriction with **HTTP 200**, an empty
     * result list and `{"errors":{"plan":"..."}}`. Without carrying that note, a restricted endpoint
     * is indistinguishable from "there is no data", and the screen shows a blank section that reads
     * as a bug in the app rather than a limit of the free plan.
     */
    data class Detail<T>(val value: T, val planNote: String? = null)

    /**
     * The league table for [leagueId] in [season]. API-Football only; TheSportsDB's free tier has no
     * usable standings, so it returns empty there rather than pretending.
     *
     * **Free plans only carry seasons 2022–2024** (measured), so for a current-season match this
     * comes back empty with a [Detail.planNote] the UI shows verbatim.
     */
    suspend fun standings(leagueId: String, season: Int): Detail<List<StandingRow>> = withContext(Dispatchers.IO) {
        if (keyStore.provider() != FootballProvider.ApiFootball) return@withContext Detail(emptyList())
        val cacheKey = "$leagueId-$season"
        standingsCache[cacheKey]?.takeIf { it.isFresh(DETAIL_TTL_MS) }?.let { return@withContext it.value }
        val body = get(
            "$API_FOOTBALL_HOST/standings?league=$leagueId&season=$season",
            apiFootballKey = keyStore.apiFootballKey,
        ) ?: return@withContext standingsCache[cacheKey]?.value ?: Detail(emptyList())
        val result = Detail(parseApiFootballStandings(body), parseApiFootballPlanError(body))
        standingsCache[cacheKey] = CacheEntry(result, System.currentTimeMillis())
        result
    }

    /**
     * Previous meetings between two teams, newest first.
     *
     * **No `last` parameter**: free plans refuse it outright (measured — `{"errors":{"plan":"Free
     * plans do not have access to the Last parameter."}}` with HTTP 200). The full history is
     * fetched instead and trimmed to [limit] here, which costs the same one request and actually
     * works.
     */
    suspend fun headToHead(homeTeamId: String, awayTeamId: String, limit: Int = 10): Detail<List<FootballMatch>> =
        withContext(Dispatchers.IO) {
            if (keyStore.provider() != FootballProvider.ApiFootball) return@withContext Detail(emptyList())
            val cacheKey = "$homeTeamId-$awayTeamId"
            h2hCache[cacheKey]?.takeIf { it.isFresh(DETAIL_TTL_MS) }?.let { return@withContext it.value }
            val body = get(
                "$API_FOOTBALL_HOST/fixtures/headtohead?h2h=$homeTeamId-$awayTeamId",
                apiFootballKey = keyStore.apiFootballKey,
            ) ?: return@withContext h2hCache[cacheKey]?.value ?: Detail(emptyList())
            // Identical envelope to /fixtures, so the same parser reads it -- one parser, one set of
            // status rules, no second place for them to drift apart.
            val parsed = parseApiFootballFixtures(body)
                .sortedByDescending { it.kickoffUtc ?: Instant.MIN }
                .take(limit)
            val result = Detail(parsed, parseApiFootballPlanError(body))
            h2hCache[cacheKey] = CacheEntry(result, System.currentTimeMillis())
            result
        }

    /**
     * A team's fixtures for [season], for the team page.
     *
     * Addressed by season rather than by `last`/`next`, both of which free plans refuse. The caller
     * splits the result into played and upcoming itself, which needs no extra request.
     */
    suspend fun teamFixtures(teamId: String, season: Int): Detail<List<FootballMatch>> =
        withContext(Dispatchers.IO) {
            if (keyStore.provider() != FootballProvider.ApiFootball) return@withContext Detail(emptyList())
            val cacheKey = "$teamId-$season"
            teamFixturesCache[cacheKey]?.takeIf { it.isFresh(DETAIL_TTL_MS) }?.let { return@withContext it.value }
            val body = get(
                "$API_FOOTBALL_HOST/fixtures?team=$teamId&season=$season",
                apiFootballKey = keyStore.apiFootballKey,
            ) ?: return@withContext teamFixturesCache[cacheKey]?.value ?: Detail(emptyList())
            val parsed = parseApiFootballFixtures(body).sortedByDescending { it.kickoffUtc ?: Instant.MIN }
            val result = Detail(parsed, parseApiFootballPlanError(body))
            teamFixturesCache[cacheKey] = CacheEntry(result, System.currentTimeMillis())
            result
        }

    /** Remaining daily quota as the provider itself reports it, or null when unknown. */
    suspend fun quotaRemaining(): Int? = withContext(Dispatchers.IO) {
        if (keyStore.provider() != FootballProvider.ApiFootball) return@withContext null
        val body = get("$API_FOOTBALL_HOST/status", apiFootballKey = keyStore.apiFootballKey)
            ?: return@withContext null
        parseApiFootballQuotaRemaining(body)
    }

    private fun get(url: String, apiKeyHeader: String? = null, apiFootballKey: String? = null): String? {
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        connection.apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0")
            if (apiKeyHeader != null) setRequestProperty("X-API-KEY", apiKeyHeader)
            // api-sports.io's own header. Verified against the live host: a request without it
            // returns 403 with {"errors":{"token":"Missing application key…"}}.
            if (apiFootballKey != null) setRequestProperty("x-apisports-key", apiFootballKey)
        }
        return try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) null
            else connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}

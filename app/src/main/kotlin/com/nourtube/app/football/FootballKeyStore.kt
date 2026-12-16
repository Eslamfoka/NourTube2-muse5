package com.nourtube.app.football

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * TheSportsDB's publicly documented no-signup test key. Enough for fixture lists; it cannot see
 * live in-play scores, which is the whole reason [FootballKeyStore.key] exists.
 */
const val SPORTSDB_FREE_KEY = "3"

/**
 * Holds the owner's TheSportsDB **Patreon** key, which is what unlocks live in-play scores.
 *
 * Kept in settings rather than baked into the source for two reasons: the owner is subscribing after
 * this shipped, so the app has to work before the key exists and light up afterwards without a
 * rebuild; and a key in the repo would be published to a public APK and to GitHub. It's set in
 * Settings ▸ Live scores.
 *
 * The rest of the football feature treats a blank key as "no live scores available" and hides the
 * score UI — see [FootballRepository.hasLiveScoreKey]. Nothing breaks without it.
 */
@Singleton
class FootballKeyStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The TheSportsDB premium key, or "" when the owner hasn't entered one. */
    var key: String
        get() = prefs.getString(KEY_SPORTSDB, "").orEmpty().trim()
        set(value) = prefs.edit().putString(KEY_SPORTSDB, value.trim()).apply()

    /** True when [apiFootballKey] is falling back to the bundled owner key rather than a typed one. */
    fun usingBundledApiFootballKey(): Boolean =
        prefs.getString(KEY_API_FOOTBALL, "").orEmpty().isBlank() && BUNDLED_API_FOOTBALL_KEY.isNotBlank()

    /**
     * An api-sports.io (API-Football) key — the fallback provider, added after TheSportsDB's free
     * tier measured at three fixtures a day worldwide.
     *
     * **When this is set it WINS**, because someone who entered it did so to escape the other
     * provider's limits. Its own free tier is 100 requests/day shared across every install, which is
     * why it isn't the default.
     */
    var apiFootballKey: String
        get() = prefs.getString(KEY_API_FOOTBALL, "").orEmpty().trim().ifBlank { BUNDLED_API_FOOTBALL_KEY }
        set(value) = prefs.edit().putString(KEY_API_FOOTBALL, value.trim()).apply()

    /** Which provider the repository should use, given what has been entered. */
    fun provider(): FootballProvider = when {
        apiFootballKey.isNotBlank() -> FootballProvider.ApiFootball
        else -> FootballProvider.SportsDb
    }

    /** What to put in a v1 URL path: the premium key when there is one, else the free test key. */
    fun effectiveKey(): String = key.ifBlank { SPORTSDB_FREE_KEY }

    companion object {
        private const val PREFS = "nourtube_football"
        private const val KEY_SPORTSDB = "sportsdb_premium_key"
        private const val KEY_API_FOOTBALL = "api_football_key"

        /**
         * The owner's own API-Football key, bundled so the football screen works out of the box
         * (v1.11.11) — **in the owner's build only**.
         *
         * ### Why this is gated on the flavour, and must stay gated
         *
         * The free plan allows **100 requests per DAY per key**, and a key baked into a sideloaded
         * APK is shared by every install of that APK. In the personal build that means one phone.
         * In `shared` or `plus` it would mean every person the owner ever hands the app to, all
         * drawing on the owner's single allowance — the quota would be gone within minutes of the
         * first busy evening, and the key itself would be published in a hand-out binary that
         * anyone can unzip. So hand-out builds get a blank default and their users enter their own
         * free key in Settings ▸ Live scores, exactly as before.
         *
         * A key typed into Settings always wins over this, so the owner can swap in a paid plan
         * without a rebuild.
         *
         * **Measured 2026-08-13** — this is why the football screen was blank. TheSportsDB's free
         * key returned **3 fixtures for the whole planet** that day (2 Chilean, 1 American), so the
         * owner's Egyptian Premier League / CAF filters matched nothing and the screen rendered
         * empty. The same day, this key returned **120 fixtures across 35 leagues**, and covers
         * Egypt (8 competitions), Saudi Arabia and the CAF cups.
         */
        val BUNDLED_API_FOOTBALL_KEY: String =
            if (com.nourtube.app.BuildAudience.isOwnerBuild) "fd7941d53276a11501bc0a19c760b3c1" else ""
    }
}

/** The two schedule/score back ends the app can talk to. */
enum class FootballProvider { SportsDb, ApiFootball }

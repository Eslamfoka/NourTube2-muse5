package com.nourtube.app.football

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Teams offered as one-tap follows. The owner's picks first; the rest are the usual suspects. */
val SUGGESTED_TEAMS = listOf(
    "Al Ahly", "Zamalek", "Egypt", "Pyramids", "Al Masry",
    "Real Madrid", "Barcelona", "Liverpool", "Manchester City", "Arsenal",
    "Manchester United", "Chelsea", "Bayern Munich", "Paris SG", "Inter",
)

/**
 * What the user follows: teams and competitions. Everything the football feature shows is filtered
 * through this — the raw fixture feed is *every soccer match on earth today*, hundreds of rows, which
 * is unusable as a screen and (once live scores are on a metered key) unaffordable to poll.
 *
 * [SharedPreferences] rather than DataStore for the same reason [com.nourtube.app.AppSettingsStore]
 * uses it: this is a small string set read from a background worker as well as the UI, and the
 * worker has no coroutine scope worth suspending in.
 *
 * Empty follow sets are NOT treated as "show nothing" — see [matchesFollow]. A user who hasn't
 * chosen yet should still see a sensible list, not an empty screen.
 */
@Singleton
class FootballFollowStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var followedTeams: Set<String>
        get() = prefs.getStringSet(KEY_TEAMS, DEFAULT_TEAMS).orEmpty()
        set(value) = prefs.edit().putStringSet(KEY_TEAMS, value).apply()

    var followedCompetitions: Set<String>
        get() = prefs.getStringSet(KEY_COMPETITIONS, DEFAULT_COMPETITIONS).orEmpty()
        set(value) = prefs.edit().putStringSet(KEY_COMPETITIONS, value).apply()

    fun toggleTeam(team: String) {
        val current = followedTeams.toMutableSet()
        if (!current.remove(team)) current.add(team)
        followedTeams = current
    }

    fun toggleCompetition(id: String) {
        val current = followedCompetitions.toMutableSet()
        if (!current.remove(id)) current.add(id)
        followedCompetitions = current
    }

    fun isFollowingTeam(team: String): Boolean = followedTeams.any { it.equalsTeam(team) }

    fun isFollowingCompetition(id: String): Boolean = id in followedCompetitions

    /** Emits now and on every change, so the matches screen re-filters the moment a follow flips. */
    fun flow(): Flow<Unit> = callbackFlow {
        trySend(Unit)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(Unit) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private companion object {
        const val PREFS = "nourtube_football_follows"
        const val KEY_TEAMS = "followed_teams"
        const val KEY_COMPETITIONS = "followed_competitions"

        /** First run: the owner's teams, so the screen is useful before anyone opens settings. */
        val DEFAULT_TEAMS = setOf("Al Ahly", "Zamalek", "Egypt")
        val DEFAULT_COMPETITIONS = FOOTBALL_COMPETITIONS.map { it.id }.toSet()
    }
}


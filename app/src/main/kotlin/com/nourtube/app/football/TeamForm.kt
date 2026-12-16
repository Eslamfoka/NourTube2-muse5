package com.nourtube.app.football

/**
 * A team's recent form.
 *
 * Split out of `FootballDetailViewModel.kt` so it carries no Android ViewModel with it — the
 * **desktop build compiles this file**, and the W/D/L reading (which depends on which side the team
 * was on) is exactly the kind of thing worth having one of.
 */

/**
 * A team's last results as a compact W/D/L form string, newest first — the "Last 5 matches" row.
 *
 * Pure so the win/draw/loss reading, which depends on which side the team was on, is testable. A
 * fixture with no score contributes nothing rather than a guessed result.
 */
fun teamForm(teamId: String, matches: List<FootballMatch>): List<Char> =
    matches.mapNotNull { match ->
        val home = match.homeScore ?: return@mapNotNull null
        val away = match.awayScore ?: return@mapNotNull null
        val isHome = match.homeTeamId == teamId
        val isAway = match.awayTeamId == teamId
        if (!isHome && !isAway) return@mapNotNull null
        val own = if (isHome) home else away
        val other = if (isHome) away else home
        when {
            own > other -> 'W'
            own < other -> 'L'
            else -> 'D'
        }
    }

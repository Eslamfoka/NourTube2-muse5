package com.nourtube.app.football

/**
 * Folding live scores into a day's fixtures.
 *
 * Split out of `FootballRepository.kt`, which needs a `Context` for its preferences. Pure Kotlin, so
 * the **desktop build compiles this file** — the id-then-names matching below is subtle enough that
 * a second implementation would get it subtly wrong, and the symptom would be a score quietly not
 * appearing.
 */

/**
 * Folds live scores into a fixture list: a fixture that is currently being played takes its score,
 * clock and status from the live feed, everything else is left alone.
 *
 * Matched on event id first, then on the two team names — the live feed and the day feed don't
 * always agree on ids across competitions, and losing the score because of that would be the whole
 * feature failing quietly.
 */
fun mergeLive(fixtures: List<FootballMatch>, live: List<FootballMatch>): List<FootballMatch> {
    if (live.isEmpty()) return fixtures
    val byId = live.associateBy { it.id }
    return fixtures.map { fixture ->
        val update = byId[fixture.id] ?: live.firstOrNull {
            it.homeTeam.equalsTeam(fixture.homeTeam) && it.awayTeam.equalsTeam(fixture.awayTeam)
        } ?: return@map fixture
        fixture.copy(
            status = update.status,
            homeScore = update.homeScore ?: fixture.homeScore,
            awayScore = update.awayScore ?: fixture.awayScore,
            minute = update.minute ?: fixture.minute,
            // The live feed usually omits the broadcaster; keep whatever the day feed knew.
            broadcaster = fixture.broadcaster.ifBlank { update.broadcaster },
        )
    }
}

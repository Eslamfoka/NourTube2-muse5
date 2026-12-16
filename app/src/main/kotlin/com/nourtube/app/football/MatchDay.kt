package com.nourtube.app.football

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The FotMob-style date strip and league grouping (v1.11.11).
 *
 * All pure, so the two things most likely to be wrong -- which dates the strip offers, and how
 * matches are bucketed into leagues -- are unit-testable without a network, a clock or a screen.
 */

/** One tab in the date strip. [isToday] drives the bold/underlined selection styling. */
data class MatchDayTab(
    val date: LocalDate,
    val label: String,
    val isToday: Boolean,
)

/**
 * The date strip: [back] days behind and [forward] ahead of [today], oldest first.
 *
 * Yesterday / Today / Tomorrow are named rather than dated, exactly as FotMob does, because those
 * three are the ones anyone actually reaches for; everything else reads as "Sat 15 Aug". A window
 * rather than an infinite scroll because **every new day the user opens costs one request** against
 * a 100-a-day ceiling, and an infinite strip invites spending it by flicking.
 */
fun matchDayTabs(
    today: LocalDate,
    back: Int = 7,
    forward: Int = 14,
    locale: Locale = Locale.ENGLISH,
): List<MatchDayTab> {
    val named = DateTimeFormatter.ofPattern("EEE d MMM", locale)
    return (-back..forward).map { offset ->
        val date = today.plusDays(offset.toLong())
        MatchDayTab(
            date = date,
            label = when (offset) {
                -1 -> "Yesterday"
                0 -> "Today"
                1 -> "Tomorrow"
                else -> date.format(named)
            },
            isToday = offset == 0,
        )
    }
}

/** A league's matches, in one block, as the screen renders them. */
data class LeagueSection(
    val league: String,
    val leagueId: String?,
    val logoUrl: String?,
    val matches: List<FootballMatch>,
)

/**
 * Groups [matches] into per-league sections, FotMob-style.
 *
 * Ordering rules, in priority order:
 *  1. leagues the user follows come first, so "my competitions" is at the top without a filter
 *     hiding everything else;
 *  2. then leagues with a match currently being played -- that is what someone opening the app
 *     mid-evening is looking for;
 *  3. then by earliest kick-off, so the day reads forwards.
 *
 * Within a section, matches are ordered by kick-off, with unknown times last. Grouping is by league
 * **name** because that is what the header shows and what TheSportsDB supplies; the id is carried
 * along for follow-toggling and standings, which need a stable handle.
 */
fun groupByLeague(
    matches: List<FootballMatch>,
    followedCompetitions: Set<String> = emptySet(),
): List<LeagueSection> {
    val sections = matches
        .groupBy { it.league }
        .map { (league, group) ->
            LeagueSection(
                league = league,
                leagueId = group.firstNotNullOfOrNull { it.leagueId },
                logoUrl = group.firstNotNullOfOrNull { it.leagueLogoUrl },
                matches = group.sortedWith(
                    compareBy(
                        { it.kickoffUtc?.toEpochMilli() ?: Long.MAX_VALUE },
                        { it.homeTeam },
                    ),
                ),
            )
        }

    return sections.sortedWith(
        compareByDescending<LeagueSection> { section ->
            section.leagueId != null && section.leagueId in followedCompetitions
        }
            .thenByDescending { section ->
                section.matches.any { it.status == MatchStatus.Live || it.status == MatchStatus.HalfTime }
            }
            .thenBy { section ->
                section.matches.minOfOrNull { it.kickoffUtc?.toEpochMilli() ?: Long.MAX_VALUE } ?: Long.MAX_VALUE
            }
            .thenBy { it.league },
    )
}

/**
 * The score or kick-off time a card shows, in one place so every surface words it identically.
 *
 * A live match shows the score; a finished one shows the score; anything else shows the kick-off
 * time. A live match whose score has not arrived yet shows the time rather than a fabricated "0-0"
 * -- null is "we don't know", which is not nil.
 */
fun matchCardLabel(match: FootballMatch, kickoffLabel: String): String = when {
    match.hasScore -> "${match.homeScore} - ${match.awayScore}"
    else -> kickoffLabel
}

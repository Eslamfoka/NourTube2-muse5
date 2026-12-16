package com.nourtube.app.football

/**
 * A channel candidate to show a match on, as far as this matcher cares. Kept as a tiny local shape
 * rather than depending on `IptvChannel` so the matching stays pure and unit-testable.
 */
data class ChannelCandidate(val streamId: String, val name: String)

/** A ranked suggestion for where to watch a match. Higher [score] is a better guess. */
data class ChannelSuggestion(val streamId: String, val name: String, val score: Int)

/**
 * Words in channel names that say nothing about WHICH channel it is. Stripped before comparing so
 * "beIN SPORTS HD 1" and "beIN Sports 1" line up.
 */
private val CHANNEL_NOISE = setOf(
    "hd", "sd", "fhd", "uhd", "4k", "tv", "channel", "live", "ar", "en", "arabic", "english",
)

/**
 * Finds the channels most likely to be showing a match.
 *
 * This is the point of the whole football feature: a schedule that tells you what's on is worth
 * little when you already have the channels — telling you WHICH of your channels it's on is the
 * part no general-purpose score app can do.
 *
 * Ranking, strongest signal first:
 *  - the fixture's broadcaster matching a channel name (the feed literally names the station);
 *  - a team name appearing in the channel name (dedicated club channels — Ahly TV, Zamalek TV);
 *  - the channel merely looking like a sports channel, as a weak fallback so the user still lands
 *    somewhere sensible instead of nowhere.
 *
 * Returns an EMPTY list when nothing scores — the caller then falls back to "browse Sports", which
 * is honest, rather than opening an arbitrary channel and pretending.
 */
fun findMatchChannels(
    match: FootballMatch,
    channels: List<ChannelCandidate>,
    limit: Int = 5,
): List<ChannelSuggestion> {
    if (channels.isEmpty()) return emptyList()
    val broadcasterTokens = tokenise(match.broadcaster)
    val homeTokens = tokenise(match.homeTeam)
    val awayTokens = tokenise(match.awayTeam)

    return channels.mapNotNull { channel ->
        val channelTokens = tokenise(channel.name)
        if (channelTokens.isEmpty()) return@mapNotNull null
        var score = 0

        // Broadcaster match. All of the broadcaster's words present is a near-certain hit; the
        // station number ("1" in "beIN Sports 1") matters, which is why it isn't stripped as noise.
        if (broadcasterTokens.isNotEmpty()) {
            val overlap = broadcasterTokens.count { it in channelTokens }
            if (overlap == broadcasterTokens.size) score += 100
            else if (overlap > 0) score += 25 * overlap
        }

        // A club's own channel.
        if (homeTokens.isNotEmpty() && homeTokens.all { it in channelTokens }) score += 40
        if (awayTokens.isNotEmpty() && awayTokens.all { it in channelTokens }) score += 40

        // Weak fallback: it is at least a sports channel.
        if (score == 0 && channelTokens.any { it in SPORTS_WORDS }) score += 5

        if (score == 0) null else ChannelSuggestion(channel.streamId, channel.name, score)
    }.sortedWith(compareByDescending<ChannelSuggestion> { it.score }.thenBy { it.name })
        .take(limit)
}

/** Words that mark a channel as sport, in the languages the owner's portals actually use. */
private val SPORTS_WORDS = setOf(
    "sport", "sports", "bein", "ssc", "sport1", "football", "soccer", "رياضة", "رياضية", "بي", "ان",
)

/**
 * Lowercase, split on anything that isn't a letter or digit, drop [CHANNEL_NOISE].
 *
 * Digits are deliberately KEPT: "beIN Sports 1" and "beIN Sports 2" differ only by the number, and
 * losing it would send the user to the wrong channel with full confidence.
 */
private fun tokenise(value: String): Set<String> =
    value.lowercase()
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.isNotBlank() && it !in CHANNEL_NOISE }
        .toSet()

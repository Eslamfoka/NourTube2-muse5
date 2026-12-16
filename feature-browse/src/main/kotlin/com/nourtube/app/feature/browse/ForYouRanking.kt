package com.nourtube.app.feature.browse

import com.nourtube.app.core.model.Video

/**
 * Local "For you" personalization for the Home feed (Round 6 Task 8): derive interest keywords from
 * what the user has watched, searched, and subscribed to, then reorder the already-fetched trending
 * feed so videos matching those interests float to the top. Purely local -- no network, no new data
 * source -- and a no-op (original order preserved) for a brand-new user with no signals yet, which
 * is what lets the Home screen keep calling the section "Trending" until there's something to
 * personalize by.
 *
 * Everything here is pure and unit-tested; [BrowseViewModel] just feeds it the repository data.
 */

/** Interest keywords must be at least this long -- shorter tokens ("hi", "ok") are too generic to signal a real interest. */
private const val MIN_KEYWORD_LENGTH = 3

/**
 * Common filler words (already 3+ chars, so not caught by [MIN_KEYWORD_LENGTH]) plus a few
 * video-title boilerplate words ("official", "video", "full", ...) that would otherwise dominate the
 * keyword counts without indicating any real topic interest.
 */
private val STOPWORDS = setOf(
    "the", "and", "for", "you", "your", "with", "this", "that", "from", "are", "was", "how", "why",
    "what", "when", "who", "not", "but", "all", "get", "can", "has", "had", "out", "now", "one",
    "official", "video", "full", "feat", "part", "episode", "season", "live", "new", "com", "www",
)

/** Splits on any run of non-letter/non-digit characters, so `"hip-hop mix!"` -> `["hip", "hop", "mix"]`. */
private val TOKEN_DELIMITER = Regex("[^\\p{L}\\p{N}]+")

/**
 * Lowercases [text] and splits it into interest-worthy tokens: at least [MIN_KEYWORD_LENGTH] chars,
 * not a [STOPWORDS] entry, and not purely numeric (a bare year/number isn't a topic).
 */
private fun tokenize(text: String): List<String> =
    text.lowercase()
        .split(TOKEN_DELIMITER)
        .filter { it.length >= MIN_KEYWORD_LENGTH && it !in STOPWORDS && !it.all(Char::isDigit) }

/**
 * Watch-history recency weight (A5a): the newest watches -- and anything **re-watched**, which the
 * repository moves back to the front of history -- count more, so the interest keywords (and the
 * feed that follows) shift toward what the user has actually been watching lately. Index 0 is the
 * newest entry.
 */
private fun watchRecencyWeight(index: Int): Int = when {
    index < 5 -> 3
    index < 15 -> 2
    else -> 1
}

/**
 * The user's top interest keywords, most heavily-weighted first, from every signal source combined:
 * watch-history video titles + their channel names (weighted by recency via [watchRecencyWeight], so
 * recent and re-watched topics dominate -- A5a), recent search queries, and subscribed channel names.
 * Ties break alphabetically so the result is deterministic. Empty when there are no signals at all (a
 * fresh user), which callers use to decide whether to personalize.
 */
internal fun extractInterestKeywords(
    watchTitles: List<String>,
    watchChannels: List<String>,
    searchQueries: List<String>,
    subscribedChannelNames: List<String>,
    max: Int,
): List<String> {
    val counts = HashMap<String, Int>()
    fun add(text: String, weight: Int) {
        for (token in tokenize(text)) {
            counts[token] = (counts[token] ?: 0) + weight
        }
    }
    // Watch history is newest-first; recent (and re-watched, moved to the front) entries weigh more.
    watchTitles.forEachIndexed { index, title -> add(title, watchRecencyWeight(index)) }
    watchChannels.forEachIndexed { index, channel -> add(channel, watchRecencyWeight(index)) }
    searchQueries.forEach { add(it, 1) }
    subscribedChannelNames.forEach { add(it, 1) }
    return counts.entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .take(max)
        .map { it.key }
}

/** A subscribed-channel match outweighs any possible number of keyword matches, so subscribed content always ranks ahead of non-subscribed at equal-or-lower interest. */
private const val SUBSCRIBED_BOOST = 1000

/**
 * Penalty for a video the user has already watched (A1/A5). Larger than any achievable positive
 * score ([SUBSCRIBED_BOOST] + at most a handful of keyword points), so **every** already-watched
 * video sorts below **every** unwatched one — that's what stops Home from re-surfacing videos the
 * user has already seen many times. It's a down-rank, not a hard filter, so a feed made entirely of
 * already-watched trending still renders (watched items just sink to the bottom, still ordered among
 * themselves by subscription/interest).
 */
private const val WATCHED_PENALTY = 1_000_000

/**
 * The inputs that drive the Home "For you" ranking, bundled so [BrowseViewModel] can carry them
 * through a single combined flow: the interest [keywords] (from watch/search/subscription text), the
 * set of [subscribedChannelIds] (canonical channel URLs) used to prioritize subscribed content, and
 * the set of [watchedVideoIds] used to sink already-seen videos to the bottom.
 */
internal data class ForYouSignals(
    val keywords: List<String>,
    val subscribedChannelIds: Set<String>,
    val watchedVideoIds: Set<String>,
)

/**
 * Reorders [videos] for the "For you" feed (Round 6 Task 8 + A1): each video is scored by a large
 * [SUBSCRIBED_BOOST] if its channel is in [subscribedChannelIds] (subscriptions get priority), plus
 * one point per distinct interest [keyword] appearing (as a whole token) in its title or channel
 * name, minus a dominating [WATCHED_PENALTY] if its id is in [watchedVideoIds] (already-watched
 * videos sink below everything unwatched, so Home surfaces new content instead of replaying what the
 * user has already seen). The sort is **stable**, so equal-scored videos keep their original relative
 * order (the trending feed's own ranking is the tiebreak). With no signals at all (no keywords, no
 * subscriptions, no watch history) [videos] is returned untouched.
 */
internal fun rankByInterest(
    videos: List<Video>,
    keywords: List<String>,
    subscribedChannelIds: Set<String> = emptySet(),
    watchedVideoIds: Set<String> = emptySet(),
): List<Video> {
    if (keywords.isEmpty() && subscribedChannelIds.isEmpty() && watchedVideoIds.isEmpty()) return videos
    val keywordSet = keywords.toSet()
    return videos.sortedByDescending { video ->
        val tokens = (tokenize(video.title) + tokenize(video.channelName)).toSet()
        val keywordScore = keywordSet.count { it in tokens }
        val subscribedScore = if (video.channelId != null && video.channelId in subscribedChannelIds) SUBSCRIBED_BOOST else 0
        val watchedPenalty = if (video.id in watchedVideoIds) WATCHED_PENALTY else 0
        subscribedScore + keywordScore - watchedPenalty
    }
}

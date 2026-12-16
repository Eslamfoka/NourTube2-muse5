package com.nourtube.app.feature.browse

import com.nourtube.app.core.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForYouRankingTest {

    private fun video(id: String, title: String, channelName: String = "") = Video(
        id = id,
        title = title,
        channelName = channelName,
        thumbnailUrl = "",
        durationSeconds = 1,
    )

    @Test
    fun `extractInterestKeywords counts across every source and orders by frequency`() {
        val keywords = extractInterestKeywords(
            watchTitles = listOf("Guitar Lesson", "Guitar Solo"),
            watchChannels = listOf("Music Channel"),
            searchQueries = listOf("guitar tabs"),
            subscribedChannelNames = listOf("Jazz Guitar"),
            max = 5,
        )
        // "guitar" shows up in 4 of the sources -- the clear top interest.
        assertEquals("guitar", keywords.first())
    }

    @Test
    fun `extractInterestKeywords drops stopwords, short tokens, and pure numbers`() {
        val keywords = extractInterestKeywords(
            watchTitles = listOf("The Official Video 2024 go"),
            watchChannels = emptyList(),
            searchQueries = emptyList(),
            subscribedChannelNames = emptyList(),
            max = 10,
        )
        // "the"/"official"/"video" are stopwords, "go" is under 3 chars, "2024" is pure digits.
        assertTrue(keywords.isEmpty())
    }

    @Test
    fun `extractInterestKeywords is empty when there are no signals`() {
        assertTrue(extractInterestKeywords(emptyList(), emptyList(), emptyList(), emptyList(), 10).isEmpty())
    }

    @Test
    fun `extractInterestKeywords weights recent watches above merely-frequent older ones`() {
        val watchTitles = buildList {
            add("alpha")                    // index 0 -> weight 3 (most recent)
            repeat(15) { add("filler$it") } // push later entries into the low-weight tier
            add("beta")                     // index 16 -> weight 1
            add("beta")                     // index 17 -> weight 1
        }
        val keywords = extractInterestKeywords(watchTitles, emptyList(), emptyList(), emptyList(), max = 40)
        // "alpha" (one recent watch, weight 3) outranks "beta" (two old watches, weight 1 each = 2).
        assertTrue(keywords.indexOf("alpha") < keywords.indexOf("beta"))
    }

    @Test
    fun `extractInterestKeywords caps at max, keeping the most frequent`() {
        val keywords = extractInterestKeywords(
            watchTitles = listOf("apple apple apple", "banana banana", "cherry"),
            watchChannels = emptyList(),
            searchQueries = emptyList(),
            subscribedChannelNames = emptyList(),
            max = 2,
        )
        assertEquals(listOf("apple", "banana"), keywords)
    }

    @Test
    fun `rankByInterest floats keyword matches to the top and is stable for ties`() {
        val a = video("a", "Cooking Pasta")
        val b = video("b", "Random Clip")
        val c = video("c", "Cooking Steak")
        // Input order b, a, c -> the two "cooking" matches (a then c) come first in their original
        // relative order, the non-match last.
        assertEquals(listOf(a, c, b), rankByInterest(listOf(b, a, c), listOf("cooking")))
    }

    @Test
    fun `rankByInterest with no keywords returns the list unchanged`() {
        val a = video("a", "Alpha")
        val b = video("b", "Beta")
        assertEquals(listOf(b, a), rankByInterest(listOf(b, a), emptyList()))
    }

    @Test
    fun `rankByInterest also matches on the channel name`() {
        val a = video("a", "Some Title", channelName = "Veritasium")
        val b = video("b", "Other Title", channelName = "Random")
        assertEquals(listOf(a, b), rankByInterest(listOf(b, a), listOf("veritasium")))
    }

    @Test
    fun `rankByInterest prioritizes subscribed-channel videos over keyword matches`() {
        val subscribed = video("s", "Totally Unrelated").copy(channelId = "chSub")
        val keyworded = video("k", "Cooking Show")
        // "cooking" matches `keyworded`, but the subscribed channel outranks any keyword score.
        val ranked = rankByInterest(listOf(keyworded, subscribed), listOf("cooking"), setOf("chSub"))
        assertEquals(listOf(subscribed, keyworded), ranked)
    }

    @Test
    fun `rankByInterest with only subscriptions (no keywords) still floats subscribed videos up`() {
        val sub = video("s", "Anything").copy(channelId = "chSub")
        val other = video("o", "Whatever").copy(channelId = "chOther")
        assertEquals(listOf(sub, other), rankByInterest(listOf(other, sub), emptyList(), setOf("chSub")))
    }

    @Test
    fun `rankByInterest sinks already-watched videos below unwatched ones`() {
        val watched = video("w", "Cooking Pasta")   // matches keyword but already seen
        val fresh = video("f", "Random Clip")        // no keyword match, but unwatched
        // Even though `watched` matches the "cooking" interest, it's been seen, so the unwatched
        // `fresh` video ranks first -- Home surfaces new content instead of replaying watched videos.
        val ranked = rankByInterest(
            listOf(watched, fresh),
            keywords = listOf("cooking"),
            subscribedChannelIds = emptySet(),
            watchedVideoIds = setOf("w"),
        )
        assertEquals(listOf(fresh, watched), ranked)
    }

    @Test
    fun `rankByInterest sinks a watched video even from a subscribed channel below unwatched content`() {
        val watchedSubscribed = video("ws", "Anything").copy(channelId = "chSub") // subscribed but seen
        val freshOther = video("fo", "Whatever").copy(channelId = "chOther")      // not subscribed, unseen
        val ranked = rankByInterest(
            listOf(watchedSubscribed, freshOther),
            keywords = emptyList(),
            subscribedChannelIds = setOf("chSub"),
            watchedVideoIds = setOf("ws"),
        )
        assertEquals(listOf(freshOther, watchedSubscribed), ranked)
    }
}

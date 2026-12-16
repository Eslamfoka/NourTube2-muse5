package com.nourtube.app.feature.downloads.favorites

import com.nourtube.app.ytdlp.QualityOption
import com.nourtube.app.ytdlp.YtDlpFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FavoritesCodecTest {

    private val ready = FavoriteItem(
        id = "1", url = "https://youtu.be/abc", title = "عنوان", thumbnailUrl = "https://i/t.jpg", durationSeconds = 61,
        site = "Youtube",
        options = listOf(
            QualityOption(QualityOption.Kind.VIDEO, "720p", "bv*[height<=720]+ba/b", "mp4", 1234, 720),
            QualityOption(QualityOption.Kind.AUDIO, "MP3", "ba/b", "mp3", null),
        ),
        state = FavoriteItem.State.READY, addedAt = 99,
    )

    @Test
    fun `favorites survive a save and load`() {
        val failed = ready.copy(id = "2", options = emptyList(), title = null, state = FavoriteItem.State.FAILED, failure = YtDlpFailure.PRIVATE)
        val processing = ready.copy(id = "3", options = emptyList(), state = FavoriteItem.State.PROCESSING)
        val list = listOf(ready, failed, processing)
        assertEquals(list, decodeFavorites(encodeFavorites(list)))
    }

    @Test
    fun `junk and unknown states load as nothing instead of crashing`() {
        assertEquals(emptyList<FavoriteItem>(), decodeFavorites("{oops"))
        assertEquals(emptyList<FavoriteItem>(), decodeFavorites("""[{"id":"x","url":"u","state":"FROZEN"}]"""))
    }

    @Test
    fun `a ready favorite becomes the same media the Analyze screen downloads`() {
        val media = ready.toMedia()
        assertEquals("https://youtu.be/abc", media.sourceUrl)
        assertEquals(ready.options, media.options)
        assertEquals(null, media.infoJsonPath)
    }

    @Test
    fun `the same link shared twice is recognised`() {
        assertTrue(sameLink("https://www.instagram.com/reel/abc/?igsh=xyz", "https://instagram.com/reel/abc"))
        assertTrue(sameLink("https://m.youtube.com/watch?v=abc&si=123", "https://www.youtube.com/watch?v=abc"))
        assertTrue(sameLink("https://x.com/a/status/1#frag", "HTTPS://X.COM/a/status/1"))
        assertFalse(sameLink("https://www.youtube.com/watch?v=abc", "https://www.youtube.com/watch?v=abd"))
    }
}

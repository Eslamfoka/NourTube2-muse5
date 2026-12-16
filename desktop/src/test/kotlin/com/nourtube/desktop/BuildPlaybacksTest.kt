package com.nourtube.desktop

import com.nourtube.app.core.model.StreamVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The merge of YouTube's two kinds of stream into one list of playable options.
 *
 * The mapping from NewPipeExtractor's `VideoStream` into [StreamVariant] is already covered by the
 * inherited `StreamSelectionTest`, so these tests are about the part that is genuinely new on the
 * desktop: pairing a video-only track with a separate audio track, and deciding when that is worth
 * doing at all.
 */
class BuildPlaybacksTest {

    private fun variant(height: Int, url: String = "v$height") =
        StreamVariant(url = url, qualityLabel = "${height}p", heightPx = height)

    @Test
    fun `adaptive heights above the muxed ceiling become playable`() {
        val playbacks = buildPlaybacks(
            adaptiveVideo = listOf(variant(1080), variant(720), variant(360)),
            audioUrl = "audio",
            muxed = listOf(variant(360, "muxed360")),
        )

        // 1080 is the whole point: it exists only as a video-only stream, so before this it was
        // simply unreachable and the app played 360p instead.
        assertEquals(listOf(1080, 720, 360), playbacks.map { it.heightPx })
        assertEquals("audio", playbacks.first().audioUrl)
        assertTrue(playbacks.first().isAdaptive)
    }

    @Test
    fun `a muxed stream wins a tie against an adaptive one at the same height`() {
        val playbacks = buildPlaybacks(
            adaptiveVideo = listOf(variant(360, "adaptive360")),
            audioUrl = "audio",
            muxed = listOf(variant(360, "muxed360")),
        )

        // Same picture either way, but the muxed stream carries its own audio and so cannot drift
        // out of sync. There is nothing to buy with that risk at an identical height.
        assertEquals(1, playbacks.size)
        assertEquals("muxed360", playbacks.single().videoUrl)
        assertFalse(playbacks.single().isAdaptive)
        assertNull(playbacks.single().audioUrl)
    }

    @Test
    fun `no audio track at all leaves exactly the muxed behaviour`() {
        val playbacks = buildPlaybacks(
            adaptiveVideo = listOf(variant(1080), variant(720)),
            audioUrl = null,
            muxed = listOf(variant(360)),
        )

        assertEquals(listOf(360), playbacks.map { it.heightPx })
        assertTrue(playbacks.none { it.isAdaptive })
    }

    @Test
    fun `a blank audio url is treated as no audio, not as a usable slave`() {
        val playbacks = buildPlaybacks(
            adaptiveVideo = listOf(variant(1080)),
            audioUrl = "   ",
            muxed = listOf(variant(360)),
        )

        // A blank :input-slave= would open a video with no sound and no explanation.
        assertEquals(listOf(360), playbacks.map { it.heightPx })
    }

    @Test
    fun `an adaptive stream with an unknown height is dropped rather than mis-sorted`() {
        val playbacks = buildPlaybacks(
            adaptiveVideo = listOf(StreamVariant("odd", "Unknown quality", null), variant(1080)),
            audioUrl = "audio",
            muxed = listOf(variant(360)),
        )

        // Without a height there is no way to know whether it beats what muxed already offers, and
        // an unknown-quality adaptive pair is the worst thing to gamble sync on.
        assertEquals(listOf(1080, 360), playbacks.map { it.heightPx })
    }

    @Test
    fun `everything empty yields no playbacks`() {
        assertTrue(buildPlaybacks(emptyList(), "audio", emptyList()).isEmpty())
    }

    @Test
    fun `results are sorted best first across both kinds`() {
        val playbacks = buildPlaybacks(
            adaptiveVideo = listOf(variant(2160), variant(1440)),
            audioUrl = "audio",
            muxed = listOf(variant(720), variant(360)),
        )

        assertEquals(listOf(2160, 1440, 720, 360), playbacks.map { it.heightPx })
    }
}

/** Which quality playback starts on. */
class DesktopDefaultIndexTest {

    private fun playback(height: Int?) =
        DesktopPlayback("v", null, height?.let { "${it}p" } ?: "Unknown quality", height)

    @Test
    fun `starts at 1080 when better exists, rather than at the very best`() {
        val playbacks = listOf(playback(2160), playback(1440), playback(1080), playback(720))

        // 4K is decoded in software by libVLC on whatever PC this runs on. Starting every video
        // there would trade "it plays" for "it stutters"; the higher entries stay one click away.
        assertEquals(2, desktopDefaultIndex(playbacks))
        assertEquals(1080, playbacks[desktopDefaultIndex(playbacks)].heightPx)
    }

    @Test
    fun `starts at the best available when everything is below the preference`() {
        val playbacks = listOf(playback(720), playback(360))
        assertEquals(0, desktopDefaultIndex(playbacks))
    }

    @Test
    fun `falls back to the lowest when every option is above the preference`() {
        val playbacks = listOf(playback(4320), playback(2160))
        assertEquals(1, desktopDefaultIndex(playbacks))
    }

    @Test
    fun `an unknown height is never chosen over a known one`() {
        val playbacks = listOf(playback(null), playback(720))
        assertEquals(1, desktopDefaultIndex(playbacks))
    }

    @Test
    fun `an empty list returns zero rather than throwing`() {
        assertEquals(0, desktopDefaultIndex(emptyList()))
    }
}

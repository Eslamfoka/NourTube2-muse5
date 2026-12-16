package com.nourtube.app.extractor.impl

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.services.youtube.ItagItem
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.net.URLDecoder
import java.util.Locale

/**
 * Regression tests for "Arabic-original videos play the English dub" (owner reports 2026-12-10 and
 * 2026-12-14). Covers the selector itself AND the resolver path, because the bug survived the first
 * selector fix: playback used the progressive (muxed) stream, whose one baked-in track is YouTube's
 * default and can be the dub, so the selector was never consulted.
 */
class OriginalAudioSelectionTest {

    private val savedLocale: Locale = Locale.getDefault()

    @After
    fun restoreLocale() = Locale.setDefault(savedLocale)

    private fun audio(
        id: String,
        bitrate: Int,
        type: AudioTrackType?,
        trackId: String? = null,
        name: String? = null,
        format: MediaFormat = MediaFormat.M4A,
        locale: Locale? = null,
    ): AudioStream = AudioStream.Builder()
        .setId(id)
        .setContent("https://cdn.test/$id", true)
        .setMediaFormat(format)
        .setAverageBitrate(bitrate)
        .setAudioTrackType(type)
        .setAudioTrackId(trackId)
        .setAudioTrackName(name)
        .setAudioLocale(locale)
        .build()

    private fun video(id: String, resolution: String, height: Int, videoOnly: Boolean): VideoStream {
        val itag = ItagItem(0, ItagItem.ItagType.VIDEO, MediaFormat.MPEG_4, 0)
        itag.height = height
        return VideoStream.Builder()
            .setId(id)
            .setContent("https://cdn.test/$id", true)
            .setMediaFormat(MediaFormat.MPEG_4)
            .setIsVideoOnly(videoOnly)
            .setResolution(resolution)
            .setItagItem(itag)
            .build()
    }

    private fun info(
        audios: List<AudioStream>,
        muxed: List<VideoStream> = listOf(video("muxed-360", "360p", 360, videoOnly = false)),
        videoOnly: List<VideoStream> = listOf(
            video("vo-720", "720p", 720, videoOnly = true),
            video("vo-360", "360p", 360, videoOnly = true),
        ),
        type: StreamType = StreamType.VIDEO_STREAM,
    ): StreamInfo = StreamInfo(0, "https://youtube.com/watch?v=x", "https://youtube.com/watch?v=x", type, "x", "t", 0)
        .apply {
            audioStreams = audios
            videoStreams = muxed
            videoOnlyStreams = videoOnly
        }

    /** The audio URL inside an `ntmerge://` variant, or null for a plain (muxed/HLS) URL. */
    private fun mergedAudioOf(url: String): String? =
        if (!url.startsWith("ntmerge://")) null
        else URLDecoder.decode(url.substringAfter("&a="), "UTF-8")

    // A realistic auto-dubbed Arabic video: original Arabic plus an English dub that YouTube marks
    // as its default and serves at a HIGHER bitrate than the original.
    private val arabicOriginalWithEnglishDub = listOf(
        audio("ar-orig-m4a", 129_000, AudioTrackType.ORIGINAL, "ar.4", "Arabic original", locale = Locale("ar")),
        audio("ar-orig-webm", 140_000, AudioTrackType.ORIGINAL, "ar.4", "Arabic original", MediaFormat.WEBMA_OPUS, Locale("ar")),
        audio("en-dub-m4a", 160_000, AudioTrackType.DUBBED, "en-US.3", "English (United States)", locale = Locale.US),
    )

    // --- selector -------------------------------------------------------------------------------

    @Test
    fun `explicit ORIGINAL beats an untyped track even at a lower bitrate`() {
        val original = audio("orig", 64_000, AudioTrackType.ORIGINAL)
        val untyped = audio("untyped", 256_000, null)
        assertEquals("orig", bestAudioStream(listOf(untyped, original))?.id)
    }

    @Test
    fun `untyped track named original counts as the original`() {
        val namedOriginal = audio("named", 64_000, null, name = "Arabic original")
        val untyped = audio("untyped", 256_000, null)
        assertEquals("named", bestAudioStream(listOf(untyped, namedOriginal))?.id)
    }

    @Test
    fun `fallback order without an original is untyped then secondary then dub then descriptive`() {
        val dub = audio("dub", 200_000, AudioTrackType.DUBBED)
        val descriptive = audio("desc", 300_000, AudioTrackType.DESCRIPTIVE)
        val secondary = audio("sec", 100_000, AudioTrackType.SECONDARY)
        val untyped = audio("untyped", 50_000, null)
        assertEquals("untyped", bestAudioStream(listOf(dub, descriptive, secondary, untyped))?.id)
        assertEquals("sec", bestAudioStream(listOf(dub, descriptive, secondary))?.id)
        assertEquals("dub", bestAudioStream(listOf(dub, descriptive))?.id)
        assertEquals("desc", bestAudioStream(listOf(descriptive))?.id)
    }

    @Test
    fun `device or app language never changes the pick - English device keeps the Arabic original`() {
        Locale.setDefault(Locale.ENGLISH)
        assertEquals("ar.4", bestAudioStream(arabicOriginalWithEnglishDub)?.audioTrackId)
        Locale.setDefault(Locale("ar", "EG"))
        assertEquals("ar.4", bestAudioStream(arabicOriginalWithEnglishDub)?.audioTrackId)
    }

    @Test
    fun `an English-original video keeps English on an Arabic device - Arabic is never forced`() {
        Locale.setDefault(Locale("ar", "EG"))
        val tracks = listOf(
            audio("en-orig", 128_000, AudioTrackType.ORIGINAL, "en.4", "English original", locale = Locale.ENGLISH),
            audio("ar-dub", 160_000, AudioTrackType.DUBBED, "ar.3", "Arabic", locale = Locale("ar")),
        )
        assertEquals("en-orig", bestAudioStream(tracks)?.id)
    }

    @Test
    fun `merge audio prefers an M4A copy of the original track and never swaps language for container`() {
        // Original offered as M4A and WebM: take the M4A copy of the ORIGINAL (same track id).
        assertEquals("ar-orig-m4a", mergeAudioChoice(arabicOriginalWithEnglishDub)?.id)
        // Original only as WebM, dub as M4A: keep the WebM original rather than the M4A dub.
        val webmOnlyOriginal = listOf(
            audio("ar-orig-webm", 140_000, AudioTrackType.ORIGINAL, "ar.4", format = MediaFormat.WEBMA_OPUS),
            audio("en-dub-m4a", 160_000, AudioTrackType.DUBBED, "en-US.3"),
        )
        assertEquals("ar-orig-webm", mergeAudioChoice(webmOnlyOriginal)?.id)
    }

    @Test
    fun `hasAlternateAudioTracks detects multi-language listings only`() {
        assertTrue(hasAlternateAudioTracks(arabicOriginalWithEnglishDub))
        // Untyped tracks, but two different track ids, are still multi-language.
        assertTrue(hasAlternateAudioTracks(listOf(audio("a", 1, null, "ar.4"), audio("b", 1, null, "en.3"))))
        // Single-language video: several formats/bitrates of one track.
        assertFalse(hasAlternateAudioTracks(listOf(audio("a", 1, null), audio("b", 2, null))))
        assertFalse(hasAlternateAudioTracks(listOf(audio("a", 1, AudioTrackType.ORIGINAL, "ar.4"), audio("b", 2, AudioTrackType.ORIGINAL, "ar.4"))))
    }

    // --- resolver path (what actually plays) ----------------------------------------------------

    @Test
    fun `multi-language video plays video-only plus the ORIGINAL audio, not the muxed dub`() {
        val variants = playbackVariants(info(arabicOriginalWithEnglishDub))
        assertTrue("every variant must be a merged pair", variants.all { it.url.startsWith("ntmerge://") })
        variants.forEach { assertEquals("https://cdn.test/ar-orig-m4a", mergedAudioOf(it.url)) }
        assertEquals(listOf(720, 360), variants.map { it.heightPx })
    }

    @Test
    fun `single-language video keeps the progressive stream exactly as before`() {
        val singleTrack = listOf(audio("a128", 128_000, null), audio("a64", 64_000, null))
        val variants = playbackVariants(info(singleTrack))
        assertEquals(listOf("https://cdn.test/muxed-360"), variants.map { it.url })
    }

    @Test
    fun `multi-language video with no video-only streams falls back to progressive and still plays`() {
        val variants = playbackVariants(info(arabicOriginalWithEnglishDub, videoOnly = emptyList()))
        assertEquals(listOf("https://cdn.test/muxed-360"), variants.map { it.url })
    }

    @Test
    fun `dub-only listing still plays something`() {
        val dubOnly = listOf(
            audio("en-dub", 160_000, AudioTrackType.DUBBED, "en-US.3"),
            audio("fr-dub", 150_000, AudioTrackType.DUBBED, "fr.3"),
        )
        val variants = playbackVariants(info(dubOnly))
        assertTrue(variants.isNotEmpty())
    }

    @Test
    fun `live broadcasts keep HLS even when several audio tracks are listed`() {
        val live = info(arabicOriginalWithEnglishDub, type = StreamType.LIVE_STREAM).apply { hlsUrl = "https://cdn.test/live.m3u8" }
        assertEquals(listOf("https://cdn.test/live.m3u8"), playbackVariants(live).map { it.url })
    }
}

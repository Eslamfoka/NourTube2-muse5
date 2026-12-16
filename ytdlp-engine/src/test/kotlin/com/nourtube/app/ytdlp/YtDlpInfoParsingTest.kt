package com.nourtube.app.ytdlp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class YtDlpInfoParsingTest {

    private val dashJson = """
        {"title":"Clip","webpage_url":"https://example.com/v/1","thumbnail":"https://i/t.jpg",
         "duration":61.5,"uploader":"Someone","extractor_key":"Youtube","formats":[
          {"format_id":"sb0","ext":"mhtml","vcodec":"none","acodec":"none"},
          {"format_id":"140","ext":"m4a","vcodec":"none","acodec":"mp4a","tbr":129,"filesize":1000},
          {"format_id":"139","ext":"m4a","vcodec":"none","acodec":"mp4a","tbr":49,"filesize":400},
          {"format_id":"137","ext":"mp4","vcodec":"avc1","acodec":"none","height":1080,"fps":30,"tbr":4000,"filesize":50000},
          {"format_id":"299","ext":"mp4","vcodec":"avc1","acodec":"none","height":1080,"fps":60,"tbr":6000,"filesize":80000},
          {"format_id":"136","ext":"mp4","vcodec":"avc1","acodec":"none","height":720,"fps":30,"tbr":2000,"filesize_approx":20000},
          {"format_id":"18","ext":"mp4","vcodec":"avc1","acodec":"mp4a","height":360,"tbr":500}
         ]}
    """.trimIndent()

    @Test
    fun `reads metadata and offers one row per height plus MP3`() {
        val media = parseAnalyzedMedia(dashJson, "https://share/1", "/cache/x.info.json")
        assertEquals("Clip", media.title)
        assertEquals("https://example.com/v/1", media.sourceUrl)
        assertEquals(61L, media.durationSeconds)
        assertEquals("Youtube", media.site)
        assertEquals("/cache/x.info.json", media.infoJsonPath)
        assertEquals(listOf("1080p60", "720p", "360p", "MP3"), media.options.map { it.label })
    }

    @Test
    fun `video size adds the best audio when the video stream has none`() {
        val options = parseAnalyzedMedia(dashJson, "u", null).options
        assertEquals(81000L, options[0].estimatedBytes) // 299 (80000) + 140 (1000)
        assertEquals(21000L, options[1].estimatedBytes) // filesize_approx counts
        assertNull(options[2].estimatedBytes) // muxed 360p without a size stays unknown
        assertEquals(1000L, options[3].estimatedBytes)
    }

    @Test
    fun `selectors cap the height and fall back to best`() {
        val option = parseAnalyzedMedia(dashJson, "u", null).options.first { it.height == 720 }
        // Muse 5: original-language audio is preferred explicitly, with plain "ba" as fallback.
        assertEquals(
            "bv*[height<=720]+ba[format_note*=original]/bv*[height<=720]+ba/b[height<=720]/bv*+ba/b",
            option.formatSelector,
        )
        assertEquals("mp4", option.extension)
    }

    @Test
    fun `single direct file without a formats array still yields options`() {
        val json = """{"title":"Direct","url":"https://cdn/x.mp4","ext":"mp4","extractor":"generic"}"""
        val media = parseAnalyzedMedia(json, "https://cdn/x.mp4", null)
        assertEquals(listOf("Best", "MP3"), media.options.map { it.label })
    }

    @Test
    fun `audio-only source offers only MP3`() {
        val json = """{"title":"Song","formats":[{"format_id":"a","ext":"mp3","vcodec":"none","acodec":"mp3","filesize":5}]}"""
        assertEquals(listOf("MP3"), parseAnalyzedMedia(json, "u", null).options.map { it.label })
    }

    @Test
    fun `nothing downloadable is a NO_VIDEO failure`() {
        val json = """{"title":"Page","formats":[{"format_id":"sb","vcodec":"none","acodec":"none"}]}"""
        try {
            parseAnalyzedMedia(json, "u", null)
            fail("expected YtDlpException")
        } catch (e: YtDlpException) {
            assertEquals(YtDlpFailure.NO_VIDEO, e.failure)
        }
    }

    @Test
    fun `garbage is a NO_VIDEO failure, not a crash`() {
        try {
            parseAnalyzedMedia("WARNING: something\n", "u", null)
            fail("expected YtDlpException")
        } catch (e: YtDlpException) {
            assertEquals(YtDlpFailure.NO_VIDEO, e.failure)
        }
    }

    @Test
    fun `only the merged result counts as finished output`() {
        assertTrue(isFinishedOutputName("media.mp4"))
        assertTrue(isFinishedOutputName("media.mp3"))
        assertFalse(isFinishedOutputName("media.mp4.part"))
        assertFalse(isFinishedOutputName("media.f137.mp4"))
        assertFalse(isFinishedOutputName("media.temp.mp4"))
        assertFalse(isFinishedOutputName("media.part"))
        assertFalse(isFinishedOutputName("other.mp4"))
    }
}

class YtDlpUpdateScheduleTest {
    @org.junit.Test
    fun `update runs first time, then at most daily`() {
        val day = UPDATE_INTERVAL_MS
        org.junit.Assert.assertTrue(updateDue(0L, 1_000L))
        org.junit.Assert.assertFalse(updateDue(1_000L, 1_000L + day - 1))
        org.junit.Assert.assertTrue(updateDue(1_000L, 1_000L + day))
        org.junit.Assert.assertTrue(updateDue(5_000L, 1_000L)) // clock moved backwards
    }
}

class PercentFromLineTest {
    @org.junit.Test
    fun `progress lines give their percent even without a clock ETA`() {
        org.junit.Assert.assertEquals(20.3f, percentFromLine("[download]  20.3% of ~   1.25GiB at    7.01MiB/s ETA Unknown (frag 203/1000)"))
        org.junit.Assert.assertEquals(100f, percentFromLine("[download] 100% of   48.10MiB in 00:00:05 at 9.1MiB/s"))
        org.junit.Assert.assertEquals(null, percentFromLine("[hlsnative] Downloading m3u8 manifest"))
        org.junit.Assert.assertEquals(null, percentFromLine(null))
    }
}

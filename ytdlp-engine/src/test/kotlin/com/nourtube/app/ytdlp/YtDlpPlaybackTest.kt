package com.nourtube.app.ytdlp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Muse 5: the yt-dlp playback fallback's selection rules, above all the original-audio rule. */
class YtDlpPlaybackTest {

    private val arabicOriginalWithEnglishDub = """
        {
          "title": "Arabic clip",
          "channel": "Channel",
          "channel_url": "https://www.youtube.com/channel/UCx",
          "thumbnail": "https://example.com/t.jpg",
          "duration": 120,
          "language": "ar",
          "view_count": 1000,
          "like_count": 50,
          "formats": [
            {"format_id":"18","url":"https://example.com/muxed360","ext":"mp4","vcodec":"avc1","acodec":"mp4a","height":360,"fps":30,"tbr":500},
            {"format_id":"137","url":"https://example.com/v1080","ext":"mp4","vcodec":"avc1","acodec":"none","height":1080,"fps":30,"tbr":2500},
            {"format_id":"136","url":"https://example.com/v720","ext":"mp4","vcodec":"avc1","acodec":"none","height":720,"fps":60,"tbr":1500},
            {"format_id":"140-ar","url":"https://example.com/a-ar","ext":"m4a","vcodec":"none","acodec":"mp4a","abr":128,"language":"ar","format_note":"Arabic original"},
            {"format_id":"251-en","url":"https://example.com/a-en","ext":"webm","vcodec":"none","acodec":"opus","abr":160,"language":"en","format_note":"English (US) dubbed"},
            {"format_id":"sb0","url":"https://example.com/storyboard","ext":"mhtml","vcodec":"none","acodec":"none","format_note":"storyboard"}
          ],
          "subtitles": {
            "ar": [{"ext":"vtt","url":"https://example.com/ar.vtt","name":"Arabic"}],
            "en": [{"ext":"srv3","url":"https://example.com/en.srv3","name":"English"}]
          }
        }
    """.trimIndent()

    @Test
    fun `arabic original audio wins over a higher-bitrate english dub`() {
        val info = parseYtDlpPlaybackInfo(arabicOriginalWithEnglishDub)
        assertEquals("https://example.com/a-ar", info.audioUrl)
        assertEquals("audio/mp4", info.audioMimeType)
        assertTrue(info.variants.isNotEmpty())
        assertTrue(info.variants.all { it.audioUrl == "https://example.com/a-ar" })
    }

    @Test
    fun `variants are best first with height and frame rate labels`() {
        val info = parseYtDlpPlaybackInfo(arabicOriginalWithEnglishDub)
        assertEquals(listOf("1080p", "720p60"), info.variants.map { it.qualityLabel })
        assertEquals(listOf(1080, 720), info.variants.map { it.heightPx })
    }

    @Test
    fun `muxed file is withheld on a multi-language video because it may carry the dub`() {
        val info = parseYtDlpPlaybackInfo(arabicOriginalWithEnglishDub)
        assertNull(info.muxedUrl)
    }

    @Test
    fun `only manual vtt subtitles are carried`() {
        val info = parseYtDlpPlaybackInfo(arabicOriginalWithEnglishDub)
        assertEquals(listOf("ar"), info.subtitles.map { it.languageCode })
    }

    @Test
    fun `single-language video keeps its muxed file`() {
        val json = """
            {"title":"Clip","language":"en","formats":[
              {"url":"https://example.com/m720","ext":"mp4","vcodec":"avc1","acodec":"mp4a","height":720,"tbr":1200},
              {"url":"https://example.com/a","ext":"m4a","vcodec":"none","acodec":"mp4a","abr":128,"language":"en"}
            ]}
        """.trimIndent()
        val info = parseYtDlpPlaybackInfo(json)
        assertEquals("https://example.com/m720", info.muxedUrl)
        assertEquals("https://example.com/a", info.audioUrl)
    }

    @Test
    fun `nothing playable is a NO_VIDEO failure so the next client can be tried`() {
        try {
            parseYtDlpPlaybackInfo("""{"title":"x","formats":[]}""")
            fail("expected YtDlpException")
        } catch (e: YtDlpException) {
            assertEquals(YtDlpFailure.NO_VIDEO, e.failure)
        }
    }

    @Test
    fun `dash-segment and header-bound formats never reach the player`() {
        val json = """
            {"title":"Clip","language":"en","formats":[
              {"url":"https://example.com/dash720","ext":"mp4","vcodec":"avc1","acodec":"none","height":720,"protocol":"http_dash_segments"},
              {"url":"https://example.com/hdr720","ext":"mp4","vcodec":"avc1","acodec":"none","height":720,"protocol":"https","http_headers":{"X-Custom-Auth":"secret"}},
              {"url":"https://example.com/v360","ext":"mp4","vcodec":"avc1","acodec":"none","height":360,"protocol":"https"},
              {"url":"https://example.com/a","ext":"m4a","vcodec":"none","acodec":"mp4a","abr":128,"language":"en","protocol":"https"}
            ]}
        """.trimIndent()
        val info = parseYtDlpPlaybackInfo(json)
        assertEquals(listOf("https://example.com/v360"), info.variants.map { it.videoUrl })
    }

    @Test
    fun `youtube urls are recognised for client rotation and others are not`() {
        assertTrue(isYoutubeUrl("https://www.youtube.com/watch?v=abc"))
        assertTrue(isYoutubeUrl("https://youtu.be/abc"))
        assertTrue(isYoutubeUrl("https://music.youtube.com/watch?v=abc"))
        assertEquals(false, isYoutubeUrl("https://example.com/watch?v=abc"))
        assertEquals(false, isYoutubeUrl("https://notyoutube.com/watch?v=abc"))
    }
}

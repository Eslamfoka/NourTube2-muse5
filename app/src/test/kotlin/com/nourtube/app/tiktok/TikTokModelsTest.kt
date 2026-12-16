package com.nourtube.app.tiktok

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokModelsTest {

    @Test
    fun `extracts UNIVERSAL_DATA script json`() {
        val html = """
            <html><head></head><body>
            <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">{"a":1}</script>
            </body></html>
        """.trimIndent()
        assertEquals("""{"a":1}""", extractTikTokEmbeddedJson(html))
    }

    @Test
    fun `extracts SIGI_STATE script json when universal is absent`() {
        val html = """<script id="SIGI_STATE" type="application/json">{"b":2}</script>"""
        assertEquals("""{"b":2}""", extractTikTokEmbeddedJson(html))
    }

    @Test
    fun `returns null when no embedded json is present`() {
        assertNull(extractTikTokEmbeddedJson("<html><body>no data</body></html>"))
    }

    @Test
    fun `failure message is null for a success response`() {
        assertNull(parseResolverFailureMessage("""{"code":0,"data":{"videos":[]}}"""))
    }

    @Test
    fun `failure message surfaces the tikwm rate-limit msg`() {
        val failure = parseResolverFailureMessage(
            """{"code":-1,"msg":"Free Api Limit: 1 request/second","processed_time":0}""",
        )
        assertEquals("Free Api Limit: 1 request/second", failure)
        assertTrue(isResolverRateLimit(failure!!))
    }

    @Test
    fun `failure message falls back to the code when msg is absent`() {
        assertEquals("resolver error (code -1)", parseResolverFailureMessage("""{"code":-1}"""))
    }

    @Test
    fun `failure message reports non-JSON responses`() {
        assertEquals("unexpected response (not JSON)", parseResolverFailureMessage("<html>WAF</html>"))
    }

    @Test
    fun `non rate-limit failures are not retried as rate limits`() {
        assertTrue(!isResolverRateLimit("url parse error"))
    }

    @Test
    fun `extracts facebook browser native HD url, unescaping slashes`() {
        val html = """...,"browser_native_hd_url":"https:\/\/video.fb\/hd.mp4?e=1&3=x","browser_native_sd_url":"https:\/\/video.fb\/sd.mp4"..."""
        assertEquals("https://video.fb/hd.mp4?e=1&3=x", parseFacebookVideoUrl(html))
    }

    @Test
    fun `facebook falls back to sd url when no hd`() {
        val html = """{"playable_url":"https:\/\/video.fb\/play.mp4"}"""
        assertEquals("https://video.fb/play.mp4", parseFacebookVideoUrl(html))
    }

    @Test
    fun `facebook returns null for a login-walled page with no video`() {
        assertNull(parseFacebookVideoUrl("<html>You must log in to continue</html>"))
    }

    @Test
    fun `parses an itemStruct-shaped video regardless of nesting`() {
        val json = """
            {
              "__DEFAULT_SCOPE__": {
                "webapp.video-detail": {
                  "itemInfo": {
                    "itemStruct": {
                      "id": "7300000000000000000",
                      "desc": "my caption #fyp",
                      "author": { "uniqueId": "someuser" },
                      "video": {
                        "playAddr": "https://v16.tiktokcdn.com/video/abc.mp4",
                        "cover": "https://p16.tiktokcdn.com/cover.jpg"
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()
        val items = parseTikTokItems(json)
        assertEquals(1, items.size)
        val v = items.single()
        assertEquals("7300000000000000000", v.id)
        assertEquals("my caption #fyp", v.description)
        assertEquals("someuser", v.author)
        assertEquals("https://v16.tiktokcdn.com/video/abc.mp4", v.playUrl)
        assertEquals("https://p16.tiktokcdn.com/cover.jpg", v.coverUrl)
        assertEquals("https://www.tiktok.com/@someuser/video/7300000000000000000", v.webUrl)
    }

    @Test
    fun `parses many videos from an item list and dedupes by id`() {
        val json = """
            {
              "ItemModule": {
                "1": { "id": "1", "desc": "a", "author": {"uniqueId":"u1"}, "video": {"playAddr":"https://x/1.mp4"} },
                "2": { "id": "2", "desc": "b", "author": {"uniqueId":"u2"}, "video": {"downloadAddr":"https://x/2.mp4"} },
                "dup": { "id": "1", "desc": "a-again", "author": {"uniqueId":"u1"}, "video": {"playAddr":"https://x/1b.mp4"} }
              }
            }
        """.trimIndent()
        val items = parseTikTokItems(json)
        assertEquals(listOf("1", "2"), items.map { it.id })
        assertEquals("https://x/1.mp4", items.first().playUrl) // first occurrence wins
    }

    @Test
    fun `skips objects without a playable http url`() {
        val json = """{"x":{"id":"9","author":{"uniqueId":"u"},"video":{"playAddr":"blob:xyz"}}}"""
        assertTrue(parseTikTokItems(json).isEmpty())
    }

    @Test
    fun `garbage json parses to empty`() {
        assertTrue(parseTikTokItems("not json").isEmpty())
        assertTrue(parseTikTokPage("<html>no script</html>").isEmpty())
    }

    @Test
    fun `resolver response prefers HD no-watermark url`() {
        val json = """
            {"code":0,"msg":"success","data":{
              "id":"7411","title":"a caption","cover":"https://p/c.jpg",
              "play":"https://v/nowm_sd.mp4","hdplay":"https://v/nowm_hd.mp4","wmplay":"https://v/wm.mp4",
              "author":{"unique_id":"zachking","nickname":"Zach King"}
            }}
        """.trimIndent()
        val v = parseResolverResponse(json)!!
        assertEquals("7411", v.id)
        assertEquals("a caption", v.description)
        assertEquals("zachking", v.author)
        assertEquals("https://v/nowm_hd.mp4", v.playUrl) // HD no-watermark preferred
    }

    @Test
    fun `resolver falls back to play then wmplay`() {
        val onlyPlay = """{"code":0,"data":{"id":"1","play":"https://v/p.mp4","author":{"unique_id":"u"}}}"""
        assertEquals("https://v/p.mp4", parseResolverResponse(onlyPlay)?.playUrl)
        val onlyWm = """{"code":0,"data":{"id":"1","wmplay":"https://v/w.mp4","author":{"unique_id":"u"}}}"""
        assertEquals("https://v/w.mp4", parseResolverResponse(onlyWm)?.playUrl)
    }

    @Test
    fun `resolver absolutes tikwm relative media paths`() {
        // tikwm returns RELATIVE paths without hd=1 — the app must absolute them (Round 12 fix
        // for the on-device "couldn't resolve any link" bug).
        val relative = """{"code":0,"data":{"id":"9","play":"/video/media/play/abc.mp4",
            "cover":"/video/cover/abc.jpg","author":{"unique_id":"u"}}}"""
        val v = parseResolverResponse(relative)!!
        assertEquals("https://www.tikwm.com/video/media/play/abc.mp4", v.playUrl)
        assertEquals("https://www.tikwm.com/video/cover/abc.jpg", v.coverUrl)
    }

    @Test
    fun `resolver search list parses videos with mixed url forms`() {
        val json = """{"code":0,"data":{"videos":[
            {"video_id":"1","title":"first","play":"/video/media/play/a.mp4","author":{"unique_id":"u1"}},
            {"id":"2","title":"second","hdplay":"https://v/hd.mp4","cover":"https://p/c.jpg","author":{"nickname":"Nick"}},
            {"id":"3","title":"no play url at all"}
        ]}}"""
        val videos = parseResolverSearchResponse(json)
        assertEquals(2, videos.size)
        assertEquals("https://www.tikwm.com/video/media/play/a.mp4", videos[0].playUrl)
        assertEquals("u1", videos[0].author)
        assertEquals("https://v/hd.mp4", videos[1].playUrl)
        assertEquals("Nick", videos[1].author)
    }

    @Test
    fun `resolver search list empty on error or garbage`() {
        assertTrue(parseResolverSearchResponse("""{"code":-1,"msg":"rate limit"}""").isEmpty())
        assertTrue(parseResolverSearchResponse("nope").isEmpty())
        assertTrue(parseResolverSearchResponse("""{"code":0,"data":{}}""").isEmpty())
    }

    @Test
    fun `og resolver pulls video from meta tags either attribute order`() {
        val html = """<html><head>
            <meta property="og:title" content="A public clip"/>
            <meta content="https://cdn.site/v.mp4?a=1&amp;b=2" property="og:video:secure_url"/>
            <meta property="og:image" content="https://cdn.site/c.jpg"/>
            <meta property="og:site_name" content="Facebook"/>
        </head></html>"""
        val v = parseOgVideo(html, "https://www.facebook.com/watch/?v=123")!!
        assertEquals("https://cdn.site/v.mp4?a=1&b=2", v.playUrl) // entity-decoded
        assertEquals("A public clip", v.description)
        assertEquals("Facebook", v.author)
        assertEquals("https://www.facebook.com/watch/?v=123", v.webUrl) // shares the page, not a fake tiktok url
    }

    @Test
    fun `og title with Facebook hex references decodes to Arabic`() {
        val html = """<meta property="og:title" content="#reels #coffee #&#x642;&#x647;&#x648;&#x629;"/>
            <meta property="og:video" content="https://cdn.site/v.mp4"/>"""
        assertEquals("#reels #coffee #قهوة", parseOgVideo(html, "https://www.facebook.com/r/1")!!.description)
    }

    @Test
    fun `og title double-escaped by the page still decodes`() {
        val html = """<meta property="og:title" content="&amp;#x627;&amp;#x646; &amp;amp; ok"/>
            <meta property="og:video" content="https://cdn.site/v.mp4"/>"""
        assertEquals("ان & ok", parseOgVideo(html, "https://x/1")!!.description)
    }

    @Test
    fun `saved titles from older builds heal on read`() {
        val raw = """[{"id":"og-1","desc":"&#x627;&#x644;&#x62c;","playUrl":"https://cdn/v.mp4"}]"""
        assertEquals("الج", parseTikTokVideos(raw).single().description)
    }

    @Test
    fun `og resolver null when page has no video tag (login-walled)`() {
        assertNull(parseOgVideo("<html><meta property=\"og:title\" content=\"Login\"></html>", "https://x/1"))
    }

    @Test
    fun `resolver returns null on error code or garbage`() {
        assertNull(parseResolverResponse("""{"code":-1,"msg":"fail"}"""))
        assertNull(parseResolverResponse("""{"code":0,"data":{"id":"1"}}""")) // no play url
        assertNull(parseResolverResponse("not json"))
    }
}

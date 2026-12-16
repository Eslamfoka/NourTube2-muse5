package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsRangeTest {

    private val playlist = """
        #EXTM3U
        #EXT-X-TARGETDURATION:10
        #EXTINF:10.0,
        seg1.ts
        #EXTINF:10.5,
        seg2.ts
        #EXTINF:9.5,
        /root/seg3.ts
        #EXTINF:10.0,
        http://cdn.example.com/seg4.ts
    """.trimIndent()

    @org.junit.Test
    fun `parses segments with their EXTINF durations and resolves urls`() {
        val segments = parseHlsSegmentsWithDurations(playlist, "http://host/live/index.m3u8")
        org.junit.Assert.assertEquals(
            listOf(
                "http://host/live/seg1.ts" to 10.0,
                "http://host/live/seg2.ts" to 10.5,
                "http://host/root/seg3.ts" to 9.5,
                "http://cdn.example.com/seg4.ts" to 10.0,
            ),
            segments.map { it.url to it.durationSeconds },
        )
    }

    @org.junit.Test
    fun `segment without a preceding EXTINF gets duration zero and non-hls input parses empty`() {
        val odd = "#EXTM3U\nnaked.ts"
        org.junit.Assert.assertEquals(0.0, parseHlsSegmentsWithDurations(odd, "http://h/x.m3u8").single().durationSeconds, 0.0)
        assertTrue(parseHlsSegmentsWithDurations("just text", "http://h/x.m3u8").isEmpty())
    }

    @org.junit.Test
    fun `filterHlsSegmentsByRange keeps overlapping segments and clamps`() {
        val segments = parseHlsSegmentsWithDurations(playlist, "http://host/live/index.m3u8")
        // Timeline: seg1 [0,10s) seg2 [10,20.5s) seg3 [20.5,30s) seg4 [30,40s)

        // Mid-range overlap: 12s..25s touches seg2 and seg3.
        org.junit.Assert.assertEquals(
            listOf("http://host/live/seg2.ts", "http://host/root/seg3.ts"),
            filterHlsSegmentsByRange(segments, 12_000, 25_000),
        )
        // endMs <= 0 means "to the end".
        org.junit.Assert.assertEquals(3, filterHlsSegmentsByRange(segments, 10_000, 0).size)
        // A range past the end clamps to nothing.
        assertTrue(filterHlsSegmentsByRange(segments, 100_000, 200_000).isEmpty())
        // Full range = every segment.
        org.junit.Assert.assertEquals(4, filterHlsSegmentsByRange(segments, 0, 40_000).size)
        // Empty input stays empty.
        assertTrue(filterHlsSegmentsByRange(emptyList(), 0, 10_000).isEmpty())
    }

    @org.junit.Test
    fun `partSuffix formats the selected range`() {
        org.junit.Assert.assertEquals(" (part 05.00-15.30)", partSuffix(5 * 60_000L, 15 * 60_000L + 30_000))
        org.junit.Assert.assertEquals(" (part 00.00-1.00.00)", partSuffix(0, 3_600_000))
    }
}

class HlsPlaylistTest {

    @Test
    fun `detects a master playlist by EXT-X-STREAM-INF, a media playlist has none`() {
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000\nlow.m3u8\n"
        val media = "#EXTM3U\n#EXTINF:10.0,\nsegment0.ts\n"
        assertTrue(isHlsMasterPlaylist(master))
        assertFalse(isHlsMasterPlaylist(media))
    }

    @Test
    fun `resolves the first variant from a master playlist, relative to its own url`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
            hi/index.m3u8
        """.trimIndent()
        assertEquals(
            "http://x.com/hls/low/index.m3u8",
            resolveHlsVariantPlaylistUrl(master, "http://x.com/hls/master.m3u8"),
        )
    }

    @Test
    fun `returns null for a media playlist (not a master)`() {
        val media = "#EXTM3U\n#EXTINF:10.0,\nsegment0.ts\n"
        assertNull(resolveHlsVariantPlaylistUrl(media, "http://x.com/hls/index.m3u8"))
    }

    @Test
    fun `resolves media playlist segments relative to the playlist's own url, in order`() {
        val media = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:10
            #EXTINF:10.0,
            segment0.ts
            #EXTINF:10.0,
            segment1.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        assertEquals(
            listOf("http://x.com/hls/segment0.ts", "http://x.com/hls/segment1.ts"),
            parseHlsMediaPlaylistSegments(media, "http://x.com/hls/index.m3u8"),
        )
    }

    @Test
    fun `handles absolute segment urls unchanged`() {
        val media = "#EXTM3U\n#EXTINF:10.0,\nhttp://cdn.example.com/seg0.ts\n"
        assertEquals(
            listOf("http://cdn.example.com/seg0.ts"),
            parseHlsMediaPlaylistSegments(media, "http://x.com/hls/index.m3u8"),
        )
    }

    @Test
    fun `handles root-relative segment urls against the playlist's own origin`() {
        val media = "#EXTM3U\n#EXTINF:10.0,\n/cdn/seg0.ts\n"
        assertEquals(
            listOf("http://x.com/cdn/seg0.ts"),
            parseHlsMediaPlaylistSegments(media, "http://x.com/hls/index.m3u8"),
        )
    }

    @Test
    fun `an empty or non-HLS playlist yields no segments rather than misparsing text`() {
        assertEquals(emptyList<String>(), parseHlsMediaPlaylistSegments("", "http://x.com/hls/index.m3u8"))
        assertEquals(
            emptyList<String>(),
            parseHlsMediaPlaylistSegments("not an hls playlist", "http://x.com/hls/index.m3u8"),
        )
    }
}

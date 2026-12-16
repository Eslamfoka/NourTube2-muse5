package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvModelsTest {

    private val creds = IptvCredentials("http://host:8080", "user", "pass")

    @Test
    fun `live stream url defaults to ts`() {
        assertEquals(
            "http://host:8080/live/user/pass/123.ts",
            xtreamLiveStreamUrl(creds, "123"),
        )
    }

    @Test
    fun `live stream url honors an explicit extension`() {
        assertEquals(
            "http://host:8080/live/user/pass/123.m3u8",
            xtreamLiveStreamUrl(creds, "123", extension = "m3u8"),
        )
    }

    @Test
    fun `normalize adds scheme and strips slash and player_api`() {
        assertEquals("http://host:8080", normalizeIptvServerUrl("host:8080/"))
        assertEquals("http://host:8080", normalizeIptvServerUrl("http://host:8080/player_api.php"))
        assertEquals("", normalizeIptvServerUrl("   "))
    }

    @Test
    fun `api url builds login and action urls`() {
        assertEquals(
            "http://host:8080/player_api.php?username=user&password=pass",
            xtreamApiUrl(creds),
        )
        assertEquals(
            "http://host:8080/player_api.php?username=user&password=pass&action=get_live_streams&category_id=5",
            xtreamApiUrl(creds, action = "get_live_streams", categoryId = "5"),
        )
    }

    @Test
    fun `api url builds a get_short_epg url with a stream id`() {
        assertEquals(
            "http://host:8080/player_api.php?username=user&password=pass&action=get_short_epg&stream_id=42",
            xtreamApiUrl(creds, action = "get_short_epg", streamId = "42"),
        )
    }

    @Test
    fun `short epg parses base64 title and description plus timestamps`() {
        // Real shape (Xtream/Ministra-compatible portals): epg_listings entries with base64-encoded
        // title/description. This test account's own portal returned an empty epg_listings array (see
        // progress notes) -- this fixture is the well-documented standard shape, not this account's.
        val json = """
            {"epg_listings":[{"id":"813","title":"TmV3cyBBdCBOb29u","description":"QSBuZXdzIHNob3c=",
            "start_timestamp":"1578916800","stop_timestamp":"1578920400"}]}
        """.trimIndent()
        assertEquals(
            listOf(IptvEpgProgram("813", "News At Noon", "A news show", 1578916800L, 1578920400L)),
            parseXtreamShortEpg(json),
        )
    }

    @Test
    fun `short epg falls back to the raw string when it isn't valid base64`() {
        val json = """{"epg_listings":[{"id":"1","title":"Not Base64!!","description":""}]}"""
        assertEquals(listOf(IptvEpgProgram("1", "Not Base64!!", "", null, null)), parseXtreamShortEpg(json))
    }

    @Test
    fun `short epg on an empty listings array (this test account's real response) returns empty`() {
        assertEquals(emptyList<IptvEpgProgram>(), parseXtreamShortEpg("""{"epg_listings":[]}"""))
    }

    @Test
    fun `short epg on malformed or missing json returns empty rather than throwing`() {
        assertEquals(emptyList<IptvEpgProgram>(), parseXtreamShortEpg("not json"))
        assertEquals(emptyList<IptvEpgProgram>(), parseXtreamShortEpg("{}"))
    }

    @Test
    fun `auth success requires auth 1 and a non-blocked status`() {
        assertTrue(parseXtreamAuthSuccess("""{"user_info":{"auth":1,"status":"Active"}}"""))
        assertTrue(parseXtreamAuthSuccess("""{"user_info":{"auth":1}}"""))
        assertFalse(parseXtreamAuthSuccess("""{"user_info":{"auth":0}}"""))
        assertFalse(parseXtreamAuthSuccess("""{"user_info":{"auth":1,"status":"Banned"}}"""))
        assertFalse(parseXtreamAuthSuccess("not json"))
    }

    @Test
    fun `parses categories and drops blank entries`() {
        val json = """[{"category_id":"1","category_name":"News"},{"category_id":"","category_name":"X"}]"""
        assertEquals(listOf(IptvCategory("1", "News")), parseXtreamCategories(json))
    }

    @Test
    fun `parses live streams and drops entries with no stream id`() {
        val json = """[{"stream_id":123,"name":"CNN","stream_icon":"http://logo","category_id":"1"},{"name":"noid"}]"""
        assertEquals(
            listOf(IptvChannel("123", "CNN", "http://logo", "1")),
            parseXtreamLiveStreams(json),
        )
    }

    @Test
    fun `parses tv_archive catch-up support and its retention window`() {
        val json = """[{"stream_id":123,"name":"CNN","category_id":"1","tv_archive":"1","tv_archive_duration":"7"}]"""
        assertEquals(
            listOf(IptvChannel("123", "CNN", null, "1", tvArchive = true, tvArchiveDurationDays = 7)),
            parseXtreamLiveStreams(json),
        )
    }

    @Test
    fun `tv_archive defaults to false and 0 days when absent`() {
        val json = """[{"stream_id":123,"name":"CNN","category_id":"1"}]"""
        assertEquals(
            listOf(IptvChannel("123", "CNN", null, "1", tvArchive = false, tvArchiveDurationDays = 0)),
            parseXtreamLiveStreams(json),
        )
    }

    @Test
    fun `catchup url uses the timeshift path convention with a UTC yyyy-MM-dd_HH-mm start`() {
        // 2020-01-13 12:00:00 UTC
        assertEquals(
            "http://host:8080/timeshift/user/pass/60/2020-01-13:12-00/123.ts",
            xtreamCatchupUrl(creds, "123", startUnixSeconds = 1578916800L, durationMinutes = 60),
        )
    }
}

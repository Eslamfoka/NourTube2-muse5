package com.nourtube.app.feature.browse

import com.nourtube.app.library.api.SubscribedChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionsExportTest {

    private fun channel(id: String, name: String) = SubscribedChannel(
        channelId = "https://www.youtube.com/channel/$id",
        name = name,
        avatarUrl = "https://example.com/$id.jpg",
        subscribedAtMillis = 1_700_000_000_000L,
    )

    @Test
    fun `an export imports straight back — the whole point of reusing NewPipe's shape`() {
        val channels = listOf(
            channel("UCaaaaaaaaaaaaaaaaaaaaaa", "الأهلي"),
            channel("UCbbbbbbbbbbbbbbbbbbbbbb", "FilGoal"),
        )
        val reimported = TakeoutSubscriptionsParser.parse(encodeSubscriptionsExport(channels))

        assertEquals(channels.map { it.channelId }, reimported.map { it.channelId })
        assertEquals(channels.map { it.name }, reimported.map { it.name })
    }

    @Test
    fun `file order is preserved, so the seeded list keeps the owner's ordering`() {
        val channels = (1..12).map { channel("UC${it.toString().padStart(22, '0')}", "Channel $it") }
        val reimported = TakeoutSubscriptionsParser.parse(encodeSubscriptionsExport(channels))
        assertEquals(channels.map { it.name }, reimported.map { it.name })
    }

    @Test
    fun `names with commas and quotes survive — they would break a CSV export`() {
        // Chosen deliberately: this is exactly what would corrupt the Takeout CSV format, and is why
        // the export writes JSON rather than the CSV the importer also accepts.
        val channels = listOf(
            channel("UCcccccccccccccccccccccc", """Ahly, Zamalek & "Friends""""),
            channel("UCdddddddddddddddddddddd", "قناة\tبمسافة"),
        )
        val reimported = TakeoutSubscriptionsParser.parse(encodeSubscriptionsExport(channels))
        assertEquals(channels.map { it.name }, reimported.map { it.name })
    }

    @Test
    fun `exporting nothing still produces a valid, importable file`() {
        val json = encodeSubscriptionsExport(emptyList())
        assertTrue(json, json.contains("\"subscriptions\""))
        assertTrue(TakeoutSubscriptionsParser.parse(json).isEmpty())
    }

    @Test
    fun `the export is NewPipe-shaped, so NewPipe can read it too`() {
        val json = encodeSubscriptionsExport(listOf(channel("UCeeeeeeeeeeeeeeeeeeeeee", "X")))
        assertTrue(json, json.contains("\"service_id\": 0"))
        assertTrue(json, json.contains("\"url\""))
        assertTrue(json, json.contains("\"name\""))
    }

    @Test
    fun `the suggested filename is dated and json`() {
        val name = subscriptionsExportFileName(1_700_000_000_000L)
        assertTrue(name, name.startsWith("nourtube_subscriptions_"))
        assertTrue(name, name.endsWith(".json"))
        // Two exports on different days shouldn't overwrite each other by default.
        assertTrue(name != subscriptionsExportFileName(1_700_000_000_000L + 3 * 24 * 3600_000L))
    }
}

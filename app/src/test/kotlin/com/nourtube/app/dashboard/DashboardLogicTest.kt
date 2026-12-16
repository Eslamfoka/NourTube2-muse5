package com.nourtube.app.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardLogicTest {

    // ---- Firestore typed-value encoding (the fiddly, silent-failure-prone part) ----

    @Test
    fun `a document round-trips through encode then decode`() {
        val fields = mapOf(
            "name" to "Islam",
            "firstSeenMs" to 1_700_000_000_000L,
            "active" to true,
            "tags" to listOf("quran", "history"),
        )
        val decoded = FirestoreCodec.decodeDocument(FirestoreCodec.encodeDocument(fields))
        assertEquals("Islam", decoded["name"])
        assertEquals(1_700_000_000_000L, decoded["firstSeenMs"])
        assertEquals(true, decoded["active"])
        assertEquals(listOf("quran", "history"), decoded["tags"])
    }

    @Test
    fun `integers encode as the string form Firestore requires`() {
        val json = FirestoreCodec.encodeDocument(mapOf("count" to 5L))
        // Firestore rejects a bare number here — it must be integerValue as a quoted string.
        assertTrue(json, json.contains("\"integerValue\":\"5\""))
    }

    @Test
    fun `a list response decodes to docs with ids taken from the resource path`() {
        val body = """
            {"documents":[
              {"name":"projects/p/databases/(default)/documents/installs/abc","fields":{"name":{"stringValue":"Ahmed"},"lastSeenMs":{"integerValue":"12345"}}},
              {"name":"projects/p/databases/(default)/documents/installs/def","fields":{"name":{"stringValue":"Sara"},"lastSeenMs":{"integerValue":"9999"}}}
            ]}
        """.trimIndent()
        val docs = FirestoreCodec.decodeCollection(body)
        assertEquals(listOf("abc", "def"), docs.map { it.id })
        assertEquals("Ahmed", docs[0].fields["name"])
        assertEquals(12345L, docs[0].fields["lastSeenMs"])
    }

    @Test
    fun `malformed or empty responses decode to nothing, never throw`() {
        assertTrue(FirestoreCodec.decodeCollection("not json").isEmpty())
        assertTrue(FirestoreCodec.decodeCollection("{}").isEmpty())
        assertTrue(FirestoreCodec.decodeDocument("garbage").isEmpty())
    }

    // ---- dashboard aggregation ----

    private fun install(id: String, name: String, lastSeenMs: Long) = FirestoreDoc(
        id = id,
        fields = mapOf("name" to name, "firstSeenMs" to 0L, "lastSeenMs" to lastSeenMs),
    )

    private fun counter(id: String, name: String, count: Long) =
        FirestoreDoc(id = id, fields = mapOf("name" to name, "count" to count))

    @Test
    fun `active users are only those seen within the window`() {
        val now = 10_000_000_000L
        val installs = listOf(
            install("a", "Recent", now - 1_000),
            install("b", "AlsoRecent", now - ACTIVE_WINDOW_MS + 1),
            install("c", "Stale", now - ACTIVE_WINDOW_MS - 1),
        )
        val snap = buildDashboardSnapshot(installs, emptyList(), emptyList(), now)
        assertEquals(3, snap.installCount)
        assertEquals(2, snap.activeUserCount)
    }

    @Test
    fun `installs are listed most-recently-seen first`() {
        val now = 10_000_000_000L
        val installs = listOf(
            install("a", "Older", now - 5_000),
            install("b", "Newer", now - 100),
        )
        val snap = buildDashboardSnapshot(installs, emptyList(), emptyList(), now)
        assertEquals(listOf("Newer", "Older"), snap.installs.map { it.name })
    }

    @Test
    fun `channels rank by count and drop the empties`() {
        val channels = listOf(
            counter("c1", "History", 2),
            counter("c2", "Quran", 7),
            counter("c3", "Dead", 0),
        )
        val snap = buildDashboardSnapshot(emptyList(), channels, emptyList(), 0)
        assertEquals(listOf("Quran", "History"), snap.topChannels.map { it.name })
        assertEquals(7L, snap.topChannels.first().count)
    }

    @Test
    fun `a counter with no name falls back to its id`() {
        val ranked = rankPopularity(listOf(FirestoreDoc("channel-42", mapOf("count" to 3L))))
        assertEquals("channel-42", ranked.single().name)
    }

    @Test
    fun `a partially written install doc degrades rather than dropping out`() {
        // An interrupted report can leave a doc with only a name; it should still count as an install.
        val snap = buildDashboardSnapshot(listOf(FirestoreDoc("x", mapOf("name" to "Half"))), emptyList(), emptyList(), 0)
        assertEquals(1, snap.installCount)
        assertEquals("Half", snap.installs.single().name)
    }

    // ---- trending ----

    @Test
    fun `only entries newly past the threshold trend`() {
        val current = listOf(
            PopularityEntry("Quran", 5),      // over, not yet notified -> trends
            PopularityEntry("History", 4),    // over, already notified   -> no
            PopularityEntry("Cooking", 2),    // under threshold          -> no
        )
        val trending = newlyTrending(current, previouslyNotified = setOf("History"))
        assertEquals(listOf("Quran"), trending.map { it.name })
    }
}

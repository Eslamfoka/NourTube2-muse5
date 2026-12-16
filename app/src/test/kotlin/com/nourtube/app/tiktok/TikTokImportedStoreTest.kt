package com.nourtube.app.tiktok

import org.junit.Assert.assertEquals
import org.junit.Test

class TikTokImportedStoreTest {

    private fun video(id: String) = TikTokVideo(
        id = id,
        description = "d$id",
        author = "a$id",
        playUrl = "https://example.com/$id.mp4",
        coverUrl = null,
    )

    @Test
    fun `new imports go to the front`() {
        val merged = mergeImported(listOf(video("1"), video("2")), video("3"))
        assertEquals(listOf("3", "1", "2"), merged.map { it.id })
    }

    @Test
    fun `re-importing an existing video moves it to the front without duplicating`() {
        val merged = mergeImported(listOf(video("1"), video("2")), video("2"))
        assertEquals(listOf("2", "1"), merged.map { it.id })
    }

    @Test
    fun `the list is capped, dropping the oldest`() {
        val current = (1..IMPORTED_CAP).map { video("$it") }
        val merged = mergeImported(current, video("new"))
        assertEquals(IMPORTED_CAP, merged.size)
        assertEquals("new", merged.first().id)
        assertEquals("${IMPORTED_CAP - 1}", merged.last().id)
    }
}

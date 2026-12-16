package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Test
import org.schabi.newpipe.extractor.Image

/**
 * [Image] is a plain `Serializable` POJO (a public constructor, no Android/network dependency),
 * so it's practical to construct directly in a plain JVM test.
 */
class ThumbnailSelectionTest {

    private fun image(url: String, height: Int): Image =
        Image(url, height, Image.WIDTH_UNKNOWN, Image.ResolutionLevel.fromHeight(height))

    @Test
    fun `picks the highest resolution thumbnail regardless of list order`() {
        val thumbnails = listOf(image("small", 90), image("large", 720), image("medium", 360))

        assertEquals("large", bestThumbnailUrl(thumbnails))
    }

    @Test
    fun `returns the only thumbnail when heights are unknown`() {
        val thumbnails = listOf(image("only", Image.HEIGHT_UNKNOWN))

        assertEquals("only", bestThumbnailUrl(thumbnails))
    }

    @Test
    fun `returns empty string for an empty list`() {
        assertEquals("", bestThumbnailUrl(emptyList()))
    }
}

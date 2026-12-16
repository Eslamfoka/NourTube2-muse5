package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.schabi.newpipe.extractor.localization.DateWrapper
import java.time.Instant

/**
 * [DateWrapper] is a plain constructible POJO (same as [org.schabi.newpipe.extractor.Image] in
 * [ThumbnailSelectionTest]), so it's practical to construct directly in a plain JVM test.
 */
class UploadDateMappingTest {

    @Test
    fun `converts a DateWrapper to its epoch millis`() {
        val instant = Instant.parse("2024-03-15T10:30:00Z")

        assertEquals(instant.toEpochMilli(), uploadedAtMillis(DateWrapper(instant)))
    }

    @Test
    fun `returns null for a null upload date`() {
        assertNull(uploadedAtMillis(null))
    }
}

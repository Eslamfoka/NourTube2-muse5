package com.nourtube.app.library.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import com.nourtube.app.core.model.Video
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LikedVideosRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore() = PreferenceDataStoreFactory.create(
        produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
    )

    @Test
    fun `videos is empty before any add`() = runTest {
        val repository = LikedVideosRepositoryImpl(newDataStore())

        assertEquals(emptyList<Video>(), repository.videos.first())
    }

    @Test
    fun `add adds video to the front, newest-added first`() = runTest {
        val repository = LikedVideosRepositoryImpl(newDataStore())

        repository.add(sampleVideo("a"))
        repository.add(sampleVideo("b"))

        assertEquals(listOf("b", "a"), repository.videos.first().map { it.id })
    }

    @Test
    fun `add is idempotent by video id`() = runTest {
        val repository = LikedVideosRepositoryImpl(newDataStore())

        repository.add(sampleVideo("a"))
        repository.add(sampleVideo("a"))

        assertEquals(1, repository.videos.first().size)
    }

    @Test
    fun `remove removes the video`() = runTest {
        val repository = LikedVideosRepositoryImpl(newDataStore())
        repository.add(sampleVideo("a"))

        repository.remove("a")

        assertEquals(emptyList<Video>(), repository.videos.first())
    }

    @Test
    fun `contains flips true then false`() = runTest {
        val repository = LikedVideosRepositoryImpl(newDataStore())

        assertFalse(repository.contains("a").first())

        repository.add(sampleVideo("a"))
        assertTrue(repository.contains("a").first())

        repository.remove("a")
        assertFalse(repository.contains("a").first())
    }

    @Test
    fun `corrupt liked-videos json decodes to empty list instead of crashing`() = runTest {
        val dataStore = newDataStore()
        dataStore.edit { prefs -> prefs[KEY_LIKED_VIDEOS] = "not json" }
        val repository = LikedVideosRepositoryImpl(dataStore)

        assertEquals(emptyList<Video>(), repository.videos.first())
    }
}

package com.nourtube.app.library.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import com.nourtube.app.library.api.Playlist
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaylistsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore() = PreferenceDataStoreFactory.create(
        produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
    )

    @Test
    fun `playlists is empty before any create`() = runTest {
        val repository = PlaylistsRepositoryImpl(newDataStore())

        assertEquals(emptyList<Playlist>(), repository.playlists.first())
    }

    @Test
    fun `create adds an empty playlist and returns its id`() = runTest {
        val repository = PlaylistsRepositoryImpl(newDataStore())

        val id = repository.create("Favorites")

        val playlists = repository.playlists.first()
        assertEquals(1, playlists.size)
        assertEquals(id, playlists.single().id)
        assertEquals("Favorites", playlists.single().name)
        assertTrue(playlists.single().videos.isEmpty())
    }

    @Test
    fun `rename updates the playlist name`() = runTest {
        val repository = PlaylistsRepositoryImpl(newDataStore())
        val id = repository.create("Old name")

        repository.rename(id, "New name")

        assertEquals("New name", repository.playlists.first().single().name)
    }

    @Test
    fun `delete removes the playlist`() = runTest {
        val repository = PlaylistsRepositoryImpl(newDataStore())
        val id = repository.create("Doomed")

        repository.delete(id)

        assertEquals(emptyList<Playlist>(), repository.playlists.first())
    }

    @Test
    fun `addVideo is idempotent by video id`() = runTest {
        val repository = PlaylistsRepositoryImpl(newDataStore())
        val id = repository.create("Mix")

        repository.addVideo(id, sampleVideo("a"))
        repository.addVideo(id, sampleVideo("a"))

        assertEquals(1, repository.playlists.first().single().videos.size)
    }

    @Test
    fun `removeVideo removes the video from the playlist`() = runTest {
        val repository = PlaylistsRepositoryImpl(newDataStore())
        val id = repository.create("Mix")
        repository.addVideo(id, sampleVideo("a"))

        repository.removeVideo(id, "a")

        assertTrue(repository.playlists.first().single().videos.isEmpty())
    }

    @Test
    fun `corrupt playlists json decodes to empty list instead of crashing`() = runTest {
        val dataStore = newDataStore()
        dataStore.edit { prefs -> prefs[KEY_PLAYLISTS] = "not json" }
        val repository = PlaylistsRepositoryImpl(dataStore)

        assertEquals(emptyList<Playlist>(), repository.playlists.first())
    }
}

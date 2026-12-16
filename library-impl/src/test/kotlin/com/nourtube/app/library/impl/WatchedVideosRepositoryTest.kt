package com.nourtube.app.library.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.nourtube.app.library.api.WatchedEntry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The watched list (v1.11.8). Two promises the owner made this feature carry, both pinned here:
 * the state survives closing the app, and nothing is deleted without saying so.
 */
class WatchedVideosRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore() = PreferenceDataStoreFactory.create(
        produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
    )

    @Test
    fun `nothing is watched to begin with`() = runTest {
        val repository = WatchedVideosRepositoryImpl(newDataStore())

        assertEquals(emptyList<WatchedEntry>(), repository.watched.first())
        assertEquals(emptySet<String>(), repository.watchedIds.first())
    }

    @Test
    fun `marking a video records it, newest-watched first`() = runTest {
        val repository = WatchedVideosRepositoryImpl(newDataStore())

        repository.markWatched(sampleVideo("a"), 1_000L)
        repository.markWatched(sampleVideo("b"), 2_000L)

        assertEquals(listOf("b", "a"), repository.watched.first().map { it.video.id })
        assertEquals(setOf("a", "b"), repository.watchedIds.first())
    }

    @Test
    fun `re-watching updates the timestamp instead of duplicating`() = runTest {
        val repository = WatchedVideosRepositoryImpl(newDataStore())

        repository.markWatched(sampleVideo("a"), 1_000L)
        repository.markWatched(sampleVideo("a"), 5_000L)

        val watched = repository.watched.first()
        assertEquals(1, watched.size)
        assertEquals(5_000L, watched.single().watchedAtMillis)
    }

    @Test
    fun `unmarking returns the video to the unwatched feed`() = runTest {
        val repository = WatchedVideosRepositoryImpl(newDataStore())
        repository.markWatched(sampleVideo("a"), 1_000L)

        repository.unmarkWatched("a")

        assertEquals(emptySet<String>(), repository.watchedIds.first())
    }

    @Test
    fun `watched state survives reopening the app`() = runTest {
        val dataStore = newDataStore()
        WatchedVideosRepositoryImpl(dataStore).markWatched(sampleVideo("a"), 1_000L)

        // A fresh instance is what the next app launch constructs.
        val reopened = WatchedVideosRepositoryImpl(dataStore)

        assertEquals(setOf("a"), reopened.watchedIds.first())
    }

    @Test
    fun `an ordinary mark never trims the list`() = runTest {
        // Trimming belongs to the weekly cycle, which reports what it removed. A write that
        // quietly dropped an entry would be exactly the silent deletion this feature forbids.
        val repository = WatchedVideosRepositoryImpl(newDataStore())

        repeat(50) { repository.markWatched(sampleVideo("v$it"), it.toLong()) }

        assertEquals(50, repository.watched.first().size)
    }

    @Test
    fun `prune removes the oldest and reports how many`() = runTest {
        val repository = WatchedVideosRepositoryImpl(newDataStore())
        repeat(10) { repository.markWatched(sampleVideo("v$it"), it.toLong()) }

        val removed = repository.prune(limit = 4)

        assertEquals(6, removed)
        // Newest-first, so the survivors are the four most recently watched.
        assertEquals(listOf("v9", "v8", "v7", "v6"), repository.watched.first().map { it.video.id })
    }

    @Test
    fun `prune under the limit removes nothing`() = runTest {
        val repository = WatchedVideosRepositoryImpl(newDataStore())
        repeat(3) { repository.markWatched(sampleVideo("v$it"), it.toLong()) }

        assertEquals(0, repository.prune(limit = 100))
        assertEquals(3, repository.watched.first().size)
    }
}

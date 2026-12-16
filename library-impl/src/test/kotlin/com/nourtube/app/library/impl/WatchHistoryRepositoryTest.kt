package com.nourtube.app.library.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import com.nourtube.app.library.api.HistoryEntry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WatchHistoryRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore() = PreferenceDataStoreFactory.create(
        produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
    )

    @Test
    fun `history is empty before any record`() = runTest {
        val repository = WatchHistoryRepositoryImpl(newDataStore())

        assertEquals(emptyList<HistoryEntry>(), repository.history.first())
    }

    @Test
    fun `record adds entry to the front, newest first`() = runTest {
        val repository = WatchHistoryRepositoryImpl(newDataStore())

        repository.record(sampleVideo("a"), 1_000L)
        repository.record(sampleVideo("b"), 2_000L)

        val result = repository.history.first()
        assertEquals(listOf("b", "a"), result.map { it.video.id })
    }

    @Test
    fun `re-watching a video moves its entry to the front instead of duplicating it`() = runTest {
        val repository = WatchHistoryRepositoryImpl(newDataStore())
        repository.record(sampleVideo("a"), 1_000L)
        repository.record(sampleVideo("b"), 2_000L)

        repository.record(sampleVideo("a"), 3_000L)

        val result = repository.history.first()
        assertEquals(listOf("a", "b"), result.map { it.video.id })
        assertEquals(3_000L, result.first().watchedAtMillis)
    }

    @Test
    fun `history is capped at 500 entries, oldest dropped first`() = runTest {
        val repository = WatchHistoryRepositoryImpl(newDataStore())
        repeat(501) { index ->
            repository.record(sampleVideo("v$index"), index.toLong())
        }

        val result = repository.history.first()

        assertEquals(500, result.size)
        assertEquals("v500", result.first().video.id)
        assertEquals("v1", result.last().video.id)
    }

    @Test
    fun `clear empties the history`() = runTest {
        val repository = WatchHistoryRepositoryImpl(newDataStore())
        repository.record(sampleVideo("a"), 1_000L)

        repository.clear()

        assertEquals(emptyList<HistoryEntry>(), repository.history.first())
    }

    @Test
    fun `corrupt history json decodes to empty list instead of crashing`() = runTest {
        val dataStore = newDataStore()
        dataStore.edit { prefs -> prefs[KEY_HISTORY] = "{{{not json" }
        val repository = WatchHistoryRepositoryImpl(dataStore)

        assertEquals(emptyList<HistoryEntry>(), repository.history.first())
    }
}

package com.nourtube.app.library.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SearchHistoryRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore() = PreferenceDataStoreFactory.create(
        produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
    )

    @Test
    fun `history is empty before any record`() = runTest {
        val repository = SearchHistoryRepositoryImpl(newDataStore())

        assertEquals(emptyList<String>(), repository.history.first())
    }

    @Test
    fun `record adds the query to the front, newest-searched first`() = runTest {
        val repository = SearchHistoryRepositoryImpl(newDataStore())

        repository.record("cats")
        repository.record("dogs")

        assertEquals(listOf("dogs", "cats"), repository.history.first())
    }

    @Test
    fun `re-searching an existing query moves it to the front instead of duplicating it`() = runTest {
        val repository = SearchHistoryRepositoryImpl(newDataStore())
        repository.record("cats")
        repository.record("dogs")

        repository.record("cats")

        val result = repository.history.first()
        assertEquals(listOf("cats", "dogs"), result)
        assertEquals(2, result.size)
    }

    @Test
    fun `history is capped at 20 entries, oldest dropped first`() = runTest {
        val repository = SearchHistoryRepositoryImpl(newDataStore())
        repeat(21) { index ->
            repository.record("query$index")
        }

        val result = repository.history.first()

        assertEquals(20, result.size)
        assertEquals("query20", result.first())
        assertEquals("query1", result.last())
    }

    @Test
    fun `clear empties the history`() = runTest {
        val repository = SearchHistoryRepositoryImpl(newDataStore())
        repository.record("cats")

        repository.clear()

        assertEquals(emptyList<String>(), repository.history.first())
    }

    @Test
    fun `corrupt search-history json decodes to empty list instead of crashing`() = runTest {
        val dataStore = newDataStore()
        dataStore.edit { prefs -> prefs[KEY_SEARCH_HISTORY] = "{{{not json" }
        val repository = SearchHistoryRepositoryImpl(dataStore)

        assertEquals(emptyList<String>(), repository.history.first())
    }
}

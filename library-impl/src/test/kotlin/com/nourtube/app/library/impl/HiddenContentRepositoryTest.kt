package com.nourtube.app.library.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HiddenContentRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore() = PreferenceDataStoreFactory.create(
        produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
    )

    @Test
    fun `hidden ids are empty before any hide`() = runTest {
        val repository = HiddenContentRepositoryImpl(newDataStore())

        assertEquals(emptySet<String>(), repository.hiddenVideoIds.first())
        assertEquals(emptySet<String>(), repository.hiddenChannelIds.first())
    }

    @Test
    fun `hideVideo adds to hiddenVideoIds without affecting hiddenChannelIds`() = runTest {
        val repository = HiddenContentRepositoryImpl(newDataStore())

        repository.hideVideo("v1")

        assertEquals(setOf("v1"), repository.hiddenVideoIds.first())
        assertEquals(emptySet<String>(), repository.hiddenChannelIds.first())
    }

    @Test
    fun `hideChannel adds to hiddenChannelIds without affecting hiddenVideoIds`() = runTest {
        val repository = HiddenContentRepositoryImpl(newDataStore())

        repository.hideChannel("c1")

        assertEquals(setOf("c1"), repository.hiddenChannelIds.first())
        assertEquals(emptySet<String>(), repository.hiddenVideoIds.first())
    }

    @Test
    fun `hiding the same id twice is idempotent`() = runTest {
        val repository = HiddenContentRepositoryImpl(newDataStore())

        repository.hideVideo("v1")
        repository.hideVideo("v1")

        assertEquals(setOf("v1"), repository.hiddenVideoIds.first())
    }

    @Test
    fun `corrupt hidden-ids json decodes to empty set instead of crashing`() = runTest {
        val dataStore = newDataStore()
        dataStore.edit { prefs ->
            prefs[KEY_HIDDEN_VIDEOS] = "not json"
            prefs[KEY_HIDDEN_CHANNELS] = "also not json"
        }
        val repository = HiddenContentRepositoryImpl(dataStore)

        assertEquals(emptySet<String>(), repository.hiddenVideoIds.first())
        assertEquals(emptySet<String>(), repository.hiddenChannelIds.first())
    }
}

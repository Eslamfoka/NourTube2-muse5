package com.nourtube.app.library.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import com.nourtube.app.library.api.UserProfile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProfileRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore() = PreferenceDataStoreFactory.create(
        produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
    )

    @Test
    fun `profile is null before any save`() = runTest {
        val repository = ProfileRepositoryImpl(newDataStore())

        assertNull(repository.profile.first())
    }

    @Test
    fun `save persists profile and observe reflects it`() = runTest {
        val repository = ProfileRepositoryImpl(newDataStore())
        val profile = UserProfile(displayName = "Nour", email = "nour@example.com", isSignedIn = true)

        repository.save(profile)

        assertEquals(profile, repository.profile.first())
    }

    @Test
    fun `corrupt profile json decodes to null instead of crashing`() = runTest {
        val dataStore = newDataStore()
        dataStore.edit { prefs -> prefs[KEY_PROFILE] = "{ not valid json" }
        val repository = ProfileRepositoryImpl(dataStore)

        assertNull(repository.profile.first())
    }
}

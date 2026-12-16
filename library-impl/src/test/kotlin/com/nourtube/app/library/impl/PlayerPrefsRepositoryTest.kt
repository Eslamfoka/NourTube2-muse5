package com.nourtube.app.library.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import com.nourtube.app.library.api.HoldSpeed
import com.nourtube.app.library.api.PlayerPrefs
import com.nourtube.app.library.api.PlayerResizeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlayerPrefsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore() = PreferenceDataStoreFactory.create(
        produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
    )

    @Test
    fun `prefs are the documented defaults before any update`() = runTest {
        val repository = PlayerPrefsRepositoryImpl(newDataStore())

        val prefs = repository.prefs.first()

        assertEquals(PlayerResizeMode.FIT, prefs.resizeMode)
        assertEquals(false, prefs.repeatEnabled)
        assertEquals(true, prefs.brightnessGestureEnabled)
        assertEquals(true, prefs.zoomGestureEnabled)
        assertEquals(HoldSpeed.X3, prefs.holdSpeed)
        assertEquals(false, prefs.autoQueueEnabled)
    }

    @Test
    fun `update persists every field and observe reflects it`() = runTest {
        val repository = PlayerPrefsRepositoryImpl(newDataStore())
        val updated = PlayerPrefs(
            resizeMode = PlayerResizeMode.ZOOM,
            repeatEnabled = true,
            brightnessGestureEnabled = false,
            zoomGestureEnabled = false,
            holdSpeed = HoldSpeed.X2,
            autoQueueEnabled = true,
        )

        repository.update { updated }

        assertEquals(updated, repository.prefs.first())
    }

    @Test
    fun `update transform receives the current value so a partial change preserves the rest`() = runTest {
        val repository = PlayerPrefsRepositoryImpl(newDataStore())
        repository.update { it.copy(resizeMode = PlayerResizeMode.FILL, holdSpeed = HoldSpeed.X2) }

        repository.update { it.copy(repeatEnabled = true) }

        val prefs = repository.prefs.first()
        assertEquals(true, prefs.repeatEnabled)
        // Untouched by the second update -- proves transform saw the first update's result, not defaults.
        assertEquals(PlayerResizeMode.FILL, prefs.resizeMode)
        assertEquals(HoldSpeed.X2, prefs.holdSpeed)
    }

    @Test
    fun `corrupt resizeMode falls back to its default without affecting other fields`() = runTest {
        val dataStore = newDataStore()
        dataStore.edit { prefs ->
            prefs[KEY_RESIZE_MODE] = "NOT_A_REAL_MODE"
            prefs[KEY_REPEAT_ENABLED] = true
        }
        val repository = PlayerPrefsRepositoryImpl(dataStore)

        val prefs = repository.prefs.first()

        assertEquals(PlayerResizeMode.FIT, prefs.resizeMode)
        assertEquals(true, prefs.repeatEnabled)
    }

    @Test
    fun `corrupt holdSpeed falls back to its default without crashing`() = runTest {
        val dataStore = newDataStore()
        dataStore.edit { prefs -> prefs[KEY_HOLD_SPEED] = "LUDICROUS_SPEED" }
        val repository = PlayerPrefsRepositoryImpl(dataStore)

        assertEquals(HoldSpeed.X3, repository.prefs.first().holdSpeed)
    }

    @Test
    fun `autoQueueEnabled round-trips and defaults false, leaving other fields untouched`() = runTest {
        val repository = PlayerPrefsRepositoryImpl(newDataStore())
        repository.update { it.copy(resizeMode = PlayerResizeMode.FILL) }

        repository.update { it.copy(autoQueueEnabled = true) }

        val prefs = repository.prefs.first()
        assertEquals(true, prefs.autoQueueEnabled)
        // Untouched by the auto-queue update -- same partial-update guarantee as every other field.
        assertEquals(PlayerResizeMode.FILL, prefs.resizeMode)
    }

    @Test
    fun `missing autoQueueEnabled key falls back to its default without affecting other fields`() = runTest {
        val dataStore = newDataStore()
        dataStore.edit { prefs -> prefs[KEY_REPEAT_ENABLED] = true }
        val repository = PlayerPrefsRepositoryImpl(dataStore)

        val prefs = repository.prefs.first()

        assertEquals(false, prefs.autoQueueEnabled)
        assertEquals(true, prefs.repeatEnabled)
    }
}

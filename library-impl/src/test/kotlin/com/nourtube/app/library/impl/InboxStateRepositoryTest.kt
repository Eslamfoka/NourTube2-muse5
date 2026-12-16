package com.nourtube.app.library.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InboxStateRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore() = PreferenceDataStoreFactory.create(
        produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
    )

    @Test
    fun `lastOpenedMillis defaults to zero`() = runTest {
        val repository = InboxStateRepositoryImpl(newDataStore())

        assertEquals(0L, repository.lastOpenedMillis.first())
    }

    @Test
    fun `markOpened persists the timestamp and observe reflects it`() = runTest {
        val repository = InboxStateRepositoryImpl(newDataStore())

        repository.markOpened(12_345L)

        assertEquals(12_345L, repository.lastOpenedMillis.first())
    }
}

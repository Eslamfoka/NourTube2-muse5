package com.nourtube.app.startup

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.turbine.test
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class StartupMessageViewModelTest {

    /**
     * Where the DataStore files live. A plain temp directory that is **never deleted while the test
     * class runs**, deliberately — this used to be a JUnit [org.junit.rules.TemporaryFolder].
     *
     * **Why it changed (v1.11.4).** This class had flaked for three sessions, most recently blocking
     * a release: `AccessDeniedException ... .preferences_pb.tmp -> .preferences_pb` inside DataStore's
     * atomic move, reported against `markOpened under ALWAYS`. That test cannot have caused it —
     * under ALWAYS `markOpened` returns before touching the store, so it never writes at all. The
     * write belonged to the *previous* test, still in flight: `storeScope.cancel()` does not await,
     * `TemporaryFolder` then deleted the directory, and the orphaned write blew up against a file
     * that was no longer there — failing whichever test happened to be running by then. That is why
     * it moved between build variants each time and looked like randomness.
     *
     * Keeping the directory alive removes the mechanism rather than papering over it: a leaked write
     * now lands harmlessly in a file nobody reads. The OS reclaims the temp directory; deleting it
     * here is exactly what caused the bug.
     *
     * (The [CoroutineExceptionHandler] on [newStoreScope] was the previous attempt at this and is
     * still right for what it covers — it just cannot catch a failure raised inside DataStore's own
     * write actor.)
     */
    private lateinit var storeDir: File

    private val dispatcher = UnconfinedTestDispatcher()

    /**
     * The scope DataStore runs on: owned by this test, cancelled in [tearDown], on
     * [Dispatchers.IO] (where DataStore puts itself by default), **and carrying an exception
     * handler**.
     *
     * All three parts earn their place, and the third was learned the hard way:
     *
     * - **Owned + cancelled**, so it doesn't outlive the test.
     * - **On IO**, because moving it to the unconfined test dispatcher made DataStore resolve
     *   synchronously and skip the deliberate `null` seed these tests assert on.
     * - **With a handler**, because cancelling does not *await* anything, so a DataStore write can
     *   still be in flight when the test ends; without a handler its failure reaches the global
     *   uncaught handler and fails whichever `runTest` starts next with "There were uncaught
     *   exceptions before the test started", accusing an innocent test. (The other half of that
     *   problem — the file being deleted underneath such a write — is fixed by [storeDir].)
     *
     * Swallowing here is correct rather than a cover-up: the scope is this test's own, and the
     * exception is a direct consequence of the fixture tearing its file down. It hides nothing
     * about production behaviour.
     */
    private fun newStoreScope() = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> },
    )

    private var storeScope = newStoreScope()

    private fun newViewModel(policy: StartupMessagePolicy) = StartupMessageViewModel(
        PreferenceDataStoreFactory.create(
            scope = storeScope,
            // A path, not a created file: DataStore makes it itself. Handing it an already-existing
            // empty file meant every first write was a *replace*, and on Windows replacing a file
            // another handle still has open is an AccessDeniedException where POSIX would simply
            // succeed — a second way this fixture could fail for reasons the app never can.
            produceFile = { File(storeDir, "test_${System.nanoTime()}.preferences_pb") },
        ),
        policy,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        storeDir = Files.createTempDirectory("startup-message-test").toFile().apply { deleteOnExit() }
        storeScope = newStoreScope()
    }

    @After
    fun tearDown() {
        storeScope.cancel()
        Dispatchers.resetMain()
    }

    /**
     * The first non-null value, skipping the unresolved seed if this collector happens to see it.
     *
     * **Why not `assertEquals(null, awaitItem())` first.** `shouldOpenWebsite` is a [StateFlow], and
     * a StateFlow gives a new subscriber only its CURRENT value — so whether the null seed is ever
     * *emitted* depends on the collector winning a race against the DataStore read. Asserting on it
     * made these two tests fail intermittently, on a different build variant each time
     * (`testPersonalDebugUnitTest`, then shared, then `testPersonalReleaseUnitTest`), which reads as
     * a mysterious flake rather than the timing assumption it actually is.
     *
     * The real product guarantee — "the launcher must not open on an unresolved value" — is that the
     * flow *starts* null, which `stateIn(initialValue = null)` gives by construction. It does not
     * need a race to prove it.
     */
    private suspend fun app.cash.turbine.ReceiveTurbine<Boolean?>.awaitResolved(): Boolean? {
        var value = awaitItem()
        while (value == null) value = awaitItem()
        return value
    }

    @Test
    fun `shouldOpenWebsite resolves true, then false after markOpened under ONCE policy`() = runTest {
        val viewModel = newViewModel(StartupMessagePolicy.ONCE)

        viewModel.shouldOpenWebsite.test {
            assertEquals(true, awaitResolved())

            viewModel.markOpened()

            assertEquals(false, awaitItem())
        }
    }

    @Test
    fun `shouldOpenWebsite stays true after markOpened under ALWAYS policy`() = runTest {
        val viewModel = newViewModel(StartupMessagePolicy.ALWAYS)

        viewModel.shouldOpenWebsite.test {
            assertEquals(true, awaitResolved())

            // markOpened is a no-op under ALWAYS: it never persists, so nothing changes.
            viewModel.markOpened()

            expectNoEvents()
        }
    }
}

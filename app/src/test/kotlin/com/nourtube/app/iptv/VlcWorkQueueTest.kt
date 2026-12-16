package com.nourtube.app.iptv

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The contract that keeps `ForegroundServiceDidNotStartInTimeException` from coming back.
 *
 * libVLC's stop/set-media/release join the demux thread, so a stream whose portal has stopped
 * answering makes them block for as long as the network read takes. Running them on the Android
 * main thread is what killed the app: `ON_STOP` called `startForegroundService()` and then blocked
 * main, so `IptvPlaybackService.onStartCommand` — which is dispatched on that same thread — could
 * not reach `startForeground()` inside Android's 10s deadline.
 *
 * These tests pin the properties that fix makes the code rely on.
 */
class VlcWorkQueueTest {

    private val pool = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "vlc-work-test").apply { isDaemon = true }
    }

    private fun queue() = VlcWorkQueue("test", pool)

    /** `android.util.Log` is not mocked in unit tests, and a deliberately slow step logs. */
    @Before
    fun silenceLog() {
        VlcWorkQueue.logger = { _, _ -> }
    }

    @After
    fun restoreLog() {
        VlcWorkQueue.logger = VlcWorkQueue.DEFAULT_LOGGER
    }

    /** THE regression test: this is exactly the ON_STOP handoff that used to kill the process. */
    @Test
    fun `a step that blocks does not block the caller`() {
        val queue = queue()
        val hung = CountDownLatch(1)
        val entered = CountDownLatch(1)

        val elapsed = measure {
            queue.post("stop") {
                entered.countDown()
                hung.await(5, TimeUnit.SECONDS) // a stop() waiting on a dead socket
            }
        }

        assertTrue("post returned in ${elapsed}ms; it must not wait for the step", elapsed < 1_000)
        assertTrue("the step should still be running", entered.await(2, TimeUnit.SECONDS))
        hung.countDown()
    }

    @Test
    fun `steps never run on the calling thread`() {
        val queue = queue()
        val ran = CountDownLatch(1)
        val stepThread = AtomicReference<Thread>()

        queue.post("stop") {
            stepThread.set(Thread.currentThread())
            ran.countDown()
        }

        assertTrue(ran.await(2, TimeUnit.SECONDS))
        assertNotEquals(Thread.currentThread(), stepThread.get())
    }

    /** stop() before release(), set-media before play(): the order libVLC requires is preserved. */
    @Test
    fun `steps run one at a time in the order they were posted`() {
        val queue = queue()
        val order = mutableListOf<String>()
        val done = CountDownLatch(3)

        queue.post("stop") { Thread.sleep(60); synchronized(order) { order += "stop" }; done.countDown() }
        queue.post("detach") { Thread.sleep(20); synchronized(order) { order += "detach" }; done.countDown() }
        queue.post("release") { synchronized(order) { order += "release" }; done.countDown() }

        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("stop", "detach", "release"), synchronized(order) { order.toList() })
    }

    /** Teardown is best-effort: one failing native call must not strand everything queued behind it. */
    @Test
    fun `a step that throws is logged and the queue keeps draining`() {
        val queue = queue()
        val failures = mutableListOf<String>()
        VlcWorkQueue.logger = { message, _ -> synchronized(failures) { failures += message } }
        val done = CountDownLatch(1)
        var lastRan = false

        queue.post("stop") { error("native stop blew up") }
        queue.post("release") { lastRan = true; done.countDown() }

        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertTrue(lastRan)
        assertEquals(1, synchronized(failures) { failures.size })
        assertTrue(synchronized(failures) { failures.first() }.contains("stop"))
        VlcWorkQueue.logger = VlcWorkQueue.DEFAULT_LOGGER
    }

    /**
     * `await` resumes only once the step has run — that is what lets the player screen's stall
     * watchdog start counting from the real open instead of from a previous stream's teardown.
     */
    @Test
    fun `await resumes after its step has run, not before`() = runBlocking {
        val queue = queue()
        val slowStopRan = CountDownLatch(1)
        var openRan = false

        queue.post("stop") { Thread.sleep(150); slowStopRan.countDown() }
        queue.await("open") { openRan = true }

        assertTrue("the open must not run before the stop it was queued behind", openRan)
        assertEquals(0L, slowStopRan.count)
    }

    @Test
    fun `await does not block the calling thread while it waits`() = runBlocking {
        val queue = queue()
        var ranOnCallerThread = true
        val caller = Thread.currentThread()

        queue.await("open") { ranOnCallerThread = Thread.currentThread() == caller }

        assertTrue(!ranOnCallerThread)
    }

    /** The breadcrumb for the next device report: a step that blocks says so. */
    @Test
    fun `a step slower than the threshold is logged`() {
        val queue = queue()
        val logged = mutableListOf<String>()
        VlcWorkQueue.logger = { message, _ -> synchronized(logged) { logged += message } }
        val done = CountDownLatch(1)

        queue.post("stop") { Thread.sleep(VlcWorkQueue.SLOW_STEP_MS + 100) }
        queue.post("release") { done.countDown() }

        assertTrue(done.await(10, TimeUnit.SECONDS))
        val messages = synchronized(logged) { logged.toList() }
        assertEquals(1, messages.size)
        assertTrue(messages.first(), messages.first().contains("stop") && messages.first().contains("blocked for"))
    }

    /** Two players (the in-app one and the background service's) must not wait on each other. */
    @Test
    fun `separate queues run in parallel`() {
        val hung = CountDownLatch(1)
        val entered = CountDownLatch(1)
        val other = CountDownLatch(1)

        queue().post("stop") { entered.countDown(); hung.await(5, TimeUnit.SECONDS) }
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        queue().post("play") { other.countDown() }

        assertTrue("a hung player must not stall another player's queue", other.await(2, TimeUnit.SECONDS))
        hung.countDown()
    }

    private fun measure(block: () -> Unit): Long {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000_000
    }
}

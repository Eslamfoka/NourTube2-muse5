package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import java.io.IOException

/**
 * The user-facing half of the "Failed to fetch video details" fix. The old message printed an
 * internal id and a verb (`Failed to fetch video details for videoId="kgaIClin81c"`) across the info
 * panel, which told the owner nothing about whether to wait, retry, or give up.
 *
 * v1.15.0 moved the classification into [classifyExtractionFailure] and the wording into
 * `networkFailureMessage`, so most of the depth now lives in their own tests. What stays here is
 * this function's own contract, plus the VPN case that motivated the move.
 */
class StreamInfoCacheTest {

    @Test
    fun `content YouTube refuses to serve says so, and does not invite a pointless retry`() {
        val message = videoDetailsErrorMessage(ContentNotAvailableException("private"))
        assertTrue(message, message.contains("private") || message.contains("removed") || message.contains("blocked"))
        assertFalse("a permanent failure shouldn't ask the user to retry: $message", message.contains("try again"))
    }

    @Test
    fun `a network failure points at the connection`() {
        val message = videoDetailsErrorMessage(IOException("timeout"))
        assertTrue(message, message.contains("connection"))
        assertTrue(message, message.contains("try again"))
    }

    @Test
    fun `a transient extraction failure invites a retry`() {
        val message = videoDetailsErrorMessage(ExtractionException("bad cipher"))
        assertTrue(message, message.contains("try again"))
    }

    @Test
    fun `an unexpected error still produces something a person can read`() {
        val message = videoDetailsErrorMessage(IllegalStateException("boom"))
        assertTrue(message, message.isNotBlank())
        assertTrue(message, message.contains("try again"))
    }

    /**
     * The regression that started the VPN investigation: this exact exception used to produce
     * "YouTube didn't answer with the details this time. Tap to try again." — advice that cannot
     * work, because the verdict is about the exit address, not the moment.
     */
    @Test
    fun `a VPN exit address rejection names the VPN when one is up`() {
        val error = SignInConfirmNotBotException("Sign in to confirm that you're not a bot")
        val message = videoDetailsErrorMessage(error, vpnActive = true)
        assertTrue(message, message.contains("VPN"))
        assertNotEquals(
            "this is the exact string the bug produced",
            "YouTube didn't answer with the details this time. Tap to try again.",
            message,
        )
    }

    /** The same verdict with no VPN running must not blame a VPN that isn't there. */
    @Test
    fun `the same rejection without a VPN does not mention one`() {
        val error = SignInConfirmNotBotException("Sign in to confirm that you're not a bot")
        val message = videoDetailsErrorMessage(error, vpnActive = false)
        assertFalse(message, message.contains("VPN"))
        assertTrue(message, message.isNotBlank())
    }

    /** The default keeps every existing call site behaving as it did before the parameter existed. */
    @Test
    fun `vpnActive defaults to false`() {
        val error = ExtractionException("x")
        assertEquals(videoDetailsErrorMessage(error), videoDetailsErrorMessage(error, vpnActive = false))
    }

    /** A rejected exit address must not be headlined as a broken video — the video is fine. */
    @Test
    fun `the headline does not blame the video for a VPN rejection`() {
        val error = SignInConfirmNotBotException("Sign in to confirm that you're not a bot")
        assertNotEquals("This video can't be played", videoDetailsErrorHeadline(error))
        assertEquals("This video can't be played", videoDetailsErrorHeadline(ContentNotAvailableException("private")))
    }

    @Test
    fun `no message leaks an internal identifier at the user`() {
        val errors = listOf(
            ContentNotAvailableException("x"),
            IOException("x"),
            ExtractionException("x"),
            IllegalStateException("x"),
            SignInConfirmNotBotException("x"),
        )
        errors.forEach { error ->
            val message = videoDetailsErrorMessage(error)
            assertFalse(message, message.contains("videoId"))
            assertFalse(message, message.contains("StreamInfo"))
        }
    }

    @Test
    fun `every branch produces a distinct message`() {
        val messages = listOf(
            videoDetailsErrorMessage(ContentNotAvailableException("x")),
            videoDetailsErrorMessage(IOException("x")),
            videoDetailsErrorMessage(ExtractionException("x")),
            videoDetailsErrorMessage(IllegalStateException("x")),
            videoDetailsErrorMessage(SignInConfirmNotBotException("x")),
        )
        assertEquals(messages.size, messages.toSet().size)
    }
}

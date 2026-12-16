package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.NetworkFailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Regression tests for the extraction half of the 2026-08-21 VPN report.
 *
 * Measured on the owner's device, through the tunnel (exit `178.105.208.231`, Hetzner, Germany):
 * YouTube's InnerTube `player` endpoint answered `HTTP 200` with `"status": "LOGIN_REQUIRED"` and
 * `"reason": "Sign in to confirm that you're not a bot"`. NewPipeExtractor turns that into
 * [SignInConfirmNotBotException] — a `ParsingException`, therefore an [ExtractionException], and
 * crucially **not** a [ContentNotAvailableException]. The app's old four-branch message function
 * tested [ContentNotAvailableException] then [ExtractionException], so this landed in the generic
 * bucket and read *"YouTube didn't answer with the details this time. Tap to try again."*
 */
class ExtractionFailureClassificationTest {

    /** The measured failure. */
    @Test
    fun `the bot challenge is classified as a rejected exit address`() {
        val error = SignInConfirmNotBotException("Sign in to confirm that you're not a bot")
        assertEquals(NetworkFailureKind.VPN_IP_REJECTED, classifyExtractionFailure(error))
    }

    /** It must NOT fall into the generic extraction bucket, which is what the bug was. */
    @Test
    fun `the bot challenge is not treated as a generic extraction failure`() {
        val error = SignInConfirmNotBotException("Sign in to confirm that you're not a bot")
        assertTrue("test premise: it really is an ExtractionException", error is ExtractionException)
        assertFalse(
            "the bot challenge must not be reported as a parsing problem",
            classifyExtractionFailure(error) == NetworkFailureKind.EXTRACTION_FAILED,
        )
    }

    @Test
    fun `a captcha challenge is rate limiting`() {
        assertEquals(
            NetworkFailureKind.RATE_LIMITED,
            classifyExtractionFailure(ReCaptchaException("captcha", "https://www.youtube.com")),
        )
    }

    @Test
    fun `genuinely unavailable content stays unavailable`() {
        listOf(
            ContentNotAvailableException("removed"),
            PrivateContentException("This video is private"),
            AgeRestrictedContentException("age restricted"),
            GeographicRestrictionException("not available in your country"),
        ).forEach {
            assertEquals(it::class.java.simpleName, NetworkFailureKind.CONTENT_UNAVAILABLE, classifyExtractionFailure(it))
        }
    }

    /**
     * The locale hazard, guarded.
     *
     * NewPipeExtractor detects the challenge by testing YouTube's `reason` for the English
     * substring `"a bot"`. That works today only because `NewPipe.init(...)` is called without a
     * localization and its default is `en`/`GB`. The same request through the same tunnel returned
     * these when the locale differed — neither contains `"a bot"`, so NewPipeExtractor would throw
     * a plain [ContentNotAvailableException] and the VPN rejection would silently start reading as
     * "private, removed, or blocked in your region" again.
     */
    @Test
    fun `a bot challenge in another language is still recognised`() {
        listOf(
            "Melde dich an, damit wir sehen, dass du kein Bot bist",
            "يُرجى تسجيل الدخول لتأكيد أنّك لست روبوت دردشة",
            "Sign in to confirm you're not a robot",
        ).forEach { reason ->
            assertEquals(
                reason,
                NetworkFailureKind.VPN_IP_REJECTED,
                classifyExtractionFailure(ContentNotAvailableException(reason)),
            )
        }
    }

    /**
     * The safety net must not be trigger-happy. `"bot"` as a bare substring would match ordinary
     * words, and mislabelling a private video as a VPN problem is its own bug.
     */
    @Test
    fun `ordinary unavailable reasons are not mistaken for a bot challenge`() {
        listOf(
            "This video is private",
            "Both parts of this playlist are unavailable",
            "The bottom half of the stream is missing",
            "Video unavailable",
        ).forEach { reason ->
            assertEquals(
                reason,
                NetworkFailureKind.CONTENT_UNAVAILABLE,
                classifyExtractionFailure(ContentNotAvailableException(reason)),
            )
        }
    }

    /**
     * The ordering that matters most in practice. NewPipeExtractor wraps socket failures in
     * [ExtractionException] — fetching YouTube's player JavaScript for `nsig` is a multi-megabyte
     * download, and a slow tunnel times it out. Testing `is ExtractionException` first would label
     * every VPN-induced timeout a parsing bug and advise a retry instead of a server change.
     */
    @Test
    fun `a network failure wrapped in an ExtractionException is reported as the network failure`() {
        val timeout = ParsingException("could not parse", IOException("fetch", SocketTimeoutException("timed out")))
        assertEquals(NetworkFailureKind.TIMED_OUT, classifyExtractionFailure(timeout))

        val dns = ExtractionException("failed", UnknownHostException("www.youtube.com"))
        assertEquals(NetworkFailureKind.DNS_UNRESOLVED, classifyExtractionFailure(dns))
    }

    @Test
    fun `a real parsing failure is still a parsing failure`() {
        assertEquals(
            NetworkFailureKind.EXTRACTION_FAILED,
            classifyExtractionFailure(ParsingException("could not find the player response")),
        )
    }

    @Test
    fun `a plain network failure is classified without any extractor type`() {
        assertEquals(NetworkFailureKind.DNS_UNRESOLVED, classifyExtractionFailure(UnknownHostException("youtube.com")))
    }

    /** Muse 5: a wrapped bot verdict is still a bot verdict (the fallback keys on it). */
    @Test
    fun `a wrapped bot challenge is still classified as a rejected exit address`() {
        val wrapped = ParsingException(
            "could not parse player response",
            SignInConfirmNotBotException("Sign in to confirm that you're not a bot"),
        )
        assertEquals(NetworkFailureKind.VPN_IP_REJECTED, classifyExtractionFailure(wrapped))
    }

    @Test
    fun `an unrelated programming error is not dressed up as a network problem`() {
        assertEquals(NetworkFailureKind.UNKNOWN, classifyExtractionFailure(IllegalStateException("boom")))
    }
}

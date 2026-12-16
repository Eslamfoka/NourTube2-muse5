package com.nourtube.app.ytdlp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpErrorClassifierTest {

    private fun check(expected: YtDlpFailure, line: String) = assertEquals(line, expected, classifyYtDlpError(line))

    @Test
    fun `real yt-dlp error lines map to the right reason`() {
        check(YtDlpFailure.PRIVATE, "ERROR: [youtube] abc: Private video. Sign in if you've been granted access to this video")
        check(YtDlpFailure.AGE_RESTRICTED, "ERROR: [youtube] abc: Sign in to confirm your age. This video may be inappropriate for some users.")
        check(YtDlpFailure.BOT_CHECK, "ERROR: [youtube] abc: Sign in to confirm you're not a bot.")
        check(YtDlpFailure.GEO_BLOCKED, "ERROR: [youtube] abc: The uploader has not made this video available in your country")
        check(YtDlpFailure.DRM, "ERROR: [generic] This video is DRM protected")
        check(YtDlpFailure.UNSUPPORTED_URL, "ERROR: Unsupported URL: https://example.com/page")
        check(YtDlpFailure.TOO_MANY_REQUESTS, "ERROR: unable to download video data: HTTP Error 429: Too Many Requests")
        check(YtDlpFailure.FORBIDDEN, "ERROR: unable to download video data: HTTP Error 403: Forbidden")
        check(YtDlpFailure.NOT_FOUND, "ERROR: [generic] Unable to download webpage: HTTP Error 404: Not Found")
        check(YtDlpFailure.NOT_FOUND, "ERROR: [youtube] abc: Video unavailable")
        check(YtDlpFailure.FORMAT_UNAVAILABLE, "ERROR: [youtube] abc: Requested format is not available")
        check(YtDlpFailure.LIVE_NOT_STARTED, "ERROR: [youtube] abc: Premieres in 3 hours")
        check(YtDlpFailure.LOGIN_REQUIRED, "ERROR: [instagram] x: Requested content is not available, rate-limit reached or login required. Use --cookies")
        check(YtDlpFailure.NO_SPACE, "OSError: [Errno 28] No space left on device")
        check(YtDlpFailure.TIMEOUT, "ERROR: Unable to download webpage: The read operation timed out")
        check(YtDlpFailure.NETWORK, "ERROR: Unable to download webpage: <urlopen error [Errno 7] No address associated with hostname> Unable to resolve host")
        // Muse 5: the bot verdict in other locales is still a bot verdict, not "unknown".
        check(YtDlpFailure.BOT_CHECK, "ERROR: [youtube] abc: Melde dich an, damit wir sehen, dass du kein Bot bist")
        check(YtDlpFailure.BOT_CHECK, "ERROR: [youtube] abc: يُرجى تسجيل الدخول لتأكيد أنّك لست روبوت دردشة")
    }

    @Test
    fun `blank or unknown text is UNKNOWN`() {
        check(YtDlpFailure.UNKNOWN, "")
        check(YtDlpFailure.UNKNOWN, "Something odd happened")
        assertEquals(YtDlpFailure.UNKNOWN, classifyYtDlpError(null))
    }

    @Test
    fun `only network-ish failures are worth an automatic retry`() {
        assertTrue(YtDlpFailure.NETWORK.isTransient())
        assertTrue(YtDlpFailure.TOO_MANY_REQUESTS.isTransient())
        assertFalse(YtDlpFailure.PRIVATE.isTransient())
        assertFalse(YtDlpFailure.DRM.isTransient())
    }
}

package com.nourtube.app.ytdlp

/**
 * Maps yt-dlp's stderr / exception text to a [YtDlpFailure], so the UI can say *why* in the
 * user's language instead of showing a Python traceback.
 *
 * Order matters: the most specific causes are checked first. A DRM page often also says
 * "unsupported", and a private video's error also contains "login". Pure, so it is unit-tested
 * against real yt-dlp error lines.
 */
fun classifyYtDlpError(text: String?): YtDlpFailure {
    val t = text?.lowercase().orEmpty()
    if (t.isBlank()) return YtDlpFailure.UNKNOWN
    return when {
        "drm" in t -> YtDlpFailure.DRM
        "no space left" in t || "enospc" in t -> YtDlpFailure.NO_SPACE
        "private video" in t || "this video is private" in t || "is private" in t -> YtDlpFailure.PRIVATE
        "sign in to confirm your age" in t || "age-restricted" in t || "age restricted" in t ||
            "inappropriate for some users" in t -> YtDlpFailure.AGE_RESTRICTED
        // Muse 5: the same verdict in other locales, plus the generic wordings YouTube uses
        // when it distrusts the exit address (VPN/datacenter). Age sign-in is checked above,
        // so "sign in to confirm" here cannot steal an age-restricted video.
        "not a bot" in t || "confirm you're not a bot" in t || "confirm you’re not a bot" in t ||
            "kein bot" in t || "kein roboter" in t || "روبوت" in t || "not a robot" in t ||
            "sign in to confirm" in t || "login_required" in t || "unusual traffic" in t ||
            "are you a robot" in t || "captcha" in t -> YtDlpFailure.BOT_CHECK
        "available in your country" in t || "geo restrict" in t || "geo-restrict" in t ||
            "blocked it in your country" in t -> YtDlpFailure.GEO_BLOCKED
        "premieres in" in t || "live event will begin" in t || "is upcoming" in t ||
            "has not started" in t -> YtDlpFailure.LIVE_NOT_STARTED
        "login required" in t || "requires login" in t || "log in" in t || "--cookies" in t ||
            "authentication" in t || ("account" in t && "sign in" in t) -> YtDlpFailure.LOGIN_REQUIRED
        "requested format is not available" in t || "format not available" in t -> YtDlpFailure.FORMAT_UNAVAILABLE
        "unsupported url" in t -> YtDlpFailure.UNSUPPORTED_URL
        "http error 429" in t || "too many requests" in t -> YtDlpFailure.TOO_MANY_REQUESTS
        "http error 403" in t || "forbidden" in t -> YtDlpFailure.FORBIDDEN
        "http error 404" in t || "not found" in t || "video unavailable" in t ||
            "has been removed" in t || "no longer available" in t -> YtDlpFailure.NOT_FOUND
        "no video formats" in t || "no video could be found" in t || "no downloadable" in t ||
            "no formats" in t -> YtDlpFailure.NO_VIDEO
        "timed out" in t || "timeout" in t -> YtDlpFailure.TIMEOUT
        "unable to resolve host" in t || "name or service not known" in t || "failed to resolve" in t ||
            "network is unreachable" in t || "connection refused" in t || "connection reset" in t ||
            "temporary failure in name resolution" in t || "unable to download webpage" in t -> YtDlpFailure.NETWORK
        else -> YtDlpFailure.UNKNOWN
    }
}

/** Retrying later can help with these. The others will fail the same way again. */
fun YtDlpFailure.isTransient(): Boolean = when (this) {
    YtDlpFailure.NETWORK, YtDlpFailure.TIMEOUT, YtDlpFailure.TOO_MANY_REQUESTS -> true
    else -> false
}

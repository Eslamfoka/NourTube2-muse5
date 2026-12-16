package com.nourtube.app.iptv

/**
 * The libVLC media options an IPTV stream is opened with.
 *
 * ## The bug this exists to prevent
 *
 * v1.11.6 added `:http-reconnect` and `:http-continuous` to fix a **VOD** problem the owner
 * reported: Xtream movies are served as progressive HTTP, and libVLC's http access module reads a
 * dropped transfer as a clean end-of-file — so a film ended mid-scene. `:http-continuous` makes it
 * re-issue a **ranged** request and carry on instead.
 *
 * They were added to the one player that serves *every* kind, unconditionally, so **live channels
 * got them too**. A live `.ts` stream has no end and no range support, so those options ask the
 * HTTP module to resume something unresumable and the initial open never completes. The owner's
 * report was exact: the channel plays in the mini preview, tapping fullscreen spins forever on a
 * black screen, and going back plays fine again.
 *
 * The two players that always worked on live — the Live screen's mini preview and each Multi-Screen
 * cell — are the ones that never added these options. That was the whole difference; the stream,
 * the URL, the account and the engine were identical.
 *
 * ## Why this is a function rather than four lines in the composable
 *
 * Inline `addOption` calls inside a `@Composable` cannot be tested, and this decision is one a
 * future round could quietly get wrong again in exactly the same way. As a pure function it is
 * pinned by [IptvMediaOptionsTest].
 *
 * @param isLiveChannel true for `live` and `direct` kinds — a continuous broadcast with no end.
 *   `movie`, `series` and `catchup` are all finite, range-serving HTTP resources and are false here.
 *   **Catch-up counts as VOD on purpose:** it is a recorded window served progressively, so it needs
 *   the reconnect options for the very reason films did.
 */
fun iptvMediaOptions(isLiveChannel: Boolean, url: String = ""): List<String> = buildList {
    // Local files (the bundled sample video, any future on-device media): every option here
    // speaks to the HTTP access module, and `:http-reconnect`/`:http-continuous` on a file MRL
    // make the VOD open fail outright (sample-mode emulator report, Dec 3 2026: live played the
    // same file fine, movie errored). Nothing network-flavoured applies to a file.
    val isLocalFile = url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")
    if (!isLocalFile) {
        // Always: a modest network buffer, and the media-player UA some portals gate playback on
        // (mirroring the API header XtreamApi sends).
        add(NETWORK_CACHING_OPTION)
        add(HTTP_USER_AGENT_OPTION)

        if (!isLiveChannel) {
            // VOD only. See the class doc: on a live stream these are what cause the endless buffer.
            add(HTTP_RECONNECT_OPTION)
            add(HTTP_CONTINUOUS_OPTION)
        }
    }
}

/**
 * The MRL handed to libVLC for [url]. libVLC's input_item_SetURI rejects a bare file path
 * ("file path instead of URL") and the open then fails outright — the sample catalogue serves
 * its bundled video as a raw internal-storage path, which was the emulator's "Couldn't play"
 * report (Dec 4 2026 logcat). A scheme-less path becomes a file:// URL; anything already
 * carrying a scheme passes through unchanged. Pure string work so it stays unit-testable.
 */
fun playableMrl(url: String): String =
    if (url.contains("://")) url else "file://" + (if (url.startsWith("/")) url else "/$url")

/** Network buffer, in milliseconds. The value every player in the app already agreed on. */
const val NETWORK_CACHING_OPTION = ":network-caching=1500"

/** Some portals refuse playback unless the request looks like a media player. */
const val HTTP_USER_AGENT_OPTION = ":http-user-agent=IPTVSmartersPro"

/** VOD only — re-issue a ranged request after a dropped transfer instead of reporting EOF. */
const val HTTP_RECONNECT_OPTION = ":http-reconnect"

/** VOD only — keep [HTTP_RECONNECT_OPTION]'s behaviour for the whole file, not just one retry. */
const val HTTP_CONTINUOUS_OPTION = ":http-continuous"

package com.nourtube.app.update

/**
 * Every route to the same update config, in the order they should be tried.
 *
 * ## Why this exists
 *
 * The owner tapped "Check for updates" with v1.11.14 (78) published and live, and was told
 * *"Couldn't check right now."* The release was fine; the host was not. Measured 2026-08-17, three
 * consecutive requests for the identical file returned **Timeout, then 429, then 503** from
 * `raw.githubusercontent.com`, while the same file answered `200` from jsDelivr and from the GitHub
 * contents API in the same minute. GitHub's own web UI was simultaneously showing "Cannot retrieve
 * latest commit at this time", so this was a service-side wobble rather than anything local.
 *
 * [fetchRemoteConfig] made **one** attempt against **one** host and mapped every non-200 to null. So
 * a transient CDN failure disabled the *forced*-update mechanism entirely — the one mechanism that
 * has to keep working, because it is how every fix reaches the owner and everyone they hand the app
 * to. A single point of failure is a poor property for the delivery path of all the others.
 *
 * ## What these are, and are not
 *
 * They are **mirrors of one source of truth**, not additional sources. All three serve the same file
 * from the same GitHub repository and branch, so the bytes are identical and nothing new is trusted:
 *
 *  1. the configured URL, unchanged and always first;
 *  2. **jsDelivr** (`cdn.jsdelivr.net/gh/<owner>/<repo>@<ref>/<path>`) — a CDN that caches GitHub
 *     content, so it commonly answers while `raw` is rate-limiting;
 *  3. the **GitHub contents API** with `Accept: application/vnd.github.raw`, a different host and a
 *     different rate-limit bucket to `raw`.
 *
 * A URL that is not a `raw.githubusercontent.com` one gets **no** invented mirrors: a self-hosted
 * config must be fetched from exactly where the owner pointed it, never from somewhere guessed.
 */
fun updateConfigMirrors(configUrl: String): List<String> {
    val primary = configUrl.trim()
    if (primary.isEmpty()) return emptyList()
    val parts = RAW_GITHUB.matchEntire(primary) ?: return listOf(primary)
    val (owner, repo, ref, path) = parts.destructured
    return listOf(
        primary,
        "https://cdn.jsdelivr.net/gh/$owner/$repo@$ref/$path",
        "https://api.github.com/repos/$owner/$repo/contents/$path?ref=$ref",
    ).distinct()
}

/** `https://raw.githubusercontent.com/<owner>/<repo>/<ref>/<path…>` */
private val RAW_GITHUB =
    Regex("""https://raw\.githubusercontent\.com/([^/]+)/([^/]+)/([^/]+)/(.+)""")

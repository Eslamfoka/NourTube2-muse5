package com.nourtube.app.tiktok

import java.net.URLEncoder

/** What the user asked for. Each maps to an ordered list of tikwm endpoints to try. */
enum class TikTokLookup { USER, HASHTAG, KEYWORD, TRENDING }

/**
 * The bare tag/handle inside what the user typed.
 *
 * **Trims BEFORE stripping the sigil, and again after.** `" #cat"` is ordinary input from a phone
 * keyboard, and `removePrefix("#")` on an untrimmed string does nothing — which would have sent the
 * literal tag `"#cat"` to the API and got nothing back for a search that looked perfectly valid.
 */
fun tikwmCleanTerm(term: String): String =
    term.trim().removePrefix("@").removePrefix("#").trim()

/**
 * Which tikwm endpoints to try, in order, for a given lookup — extracted as a pure function so the
 * routing rule is testable without a network, the same way [com.nourtube.app.player] keeps its
 * service rules in `foregroundStartOutcome()`.
 *
 * **The rule: every plan must contain at least one endpoint that is not currently walled off, and
 * walled endpoints go LAST rather than being deleted.**
 *
 * Both halves matter. Before this round each lookup had a single endpoint plus a fallback to keyword
 * search; when tikwm put Cloudflare in front of keyword search on 2026-08-10, `@user`, `#hashtag`,
 * keyword search and trending all failed in the same instant, because every fallback pointed at the
 * one endpoint that had just died. Keeping the walled ones last means the app self-heals the day
 * tikwm lifts the challenge, without another release.
 *
 * Measured 2026-08-11 by probing every endpoint directly. **HTTP 200 is not success here** — tikwm
 * answers a malformed request with 200 and `{"code":-1,...}`, which is how v1.11.6's hashtag
 * fallback failed silently:
 *
 * | endpoint + params                            | result |
 * |----------------------------------------------|--------|
 * | `/api/feed/list?region=…`                    | ✅ `code:0` — **`region` is mandatory** (`"region empty"` without it) |
 * | `/api/challenge/info?challenge_name=…`       | ✅ `code:0` — returns the numeric id |
 * | `/api/challenge/posts?challenge_id=…`        | ✅ `code:0` — **id, NOT name** (`"'challenge_id' is required."`) |
 * | `/api/feed/search?keywords=…`                | ❌ 403 Cloudflare (kept LAST, never deleted) |
 * | `/api/user/posts?unique_id=…`                | ❌ 403 Cloudflare (kept first — the right answer if it returns) |
 *
 * **What v1.11.6 got wrong.** It routed hashtag and keyword lookups to
 * `/api/challenge/posts?challenge_name=…`. That parameter does not exist, so every such lookup
 * returned `code:-1`, fell through to the walled search endpoint, and showed the user
 * "keyword search is blocked" — while the working path sat one parameter away. The 11 tests passed
 * because they only asserted *which paths were produced*, never that a path was accepted by the API.
 * A pure function cannot check an API contract; [TikTokSource] is where that now has to hold.
 *
 * Hashtag lookups are therefore **two calls** — see [tikwmChallengeInfoPath] then
 * [tikwmChallengePostsPath] — which is why they are not expressible as a flat path list and are
 * handled by the caller before this plan is consulted.
 *
 * A hashtag feed is not the same thing as keyword search: it matches a tag rather than TikTok's own
 * relevance ranking. It is a deliberate degradation, chosen because it returns real videos for the
 * user's words where the alternative is an error screen.
 */
fun tikwmLookupPaths(lookup: TikTokLookup, term: String): List<String> {
    val clean = tikwmCleanTerm(term)
    val encoded = URLEncoder.encode(clean, "UTF-8")

    val keyword = "/api/feed/search?keywords=$encoded&count=$COUNT"

    return when (lookup) {
        // Trending takes no term. region is mandatory; the caller's hashtag step covers #fyp as the
        // fallback, so there is no name-based challenge path left here to be wrong.
        TikTokLookup.TRENDING -> listOf("/api/feed/list?region=$TRENDING_REGION&count=$COUNT")
        // A blank term would query for everything or nothing depending on the endpoint's mood; the
        // caller treats an empty plan as "no results" rather than firing a meaningless request.
        else -> if (clean.isBlank()) emptyList() else when (lookup) {
            TikTokLookup.USER -> listOf("/api/user/posts?unique_id=$encoded&count=$COUNT")
            TikTokLookup.HASHTAG -> listOf(keyword)
            TikTokLookup.KEYWORD -> listOf(keyword)
            TikTokLookup.TRENDING -> emptyList() // unreachable; handled above
        }
    }
}

/**
 * The term this lookup should try the (two-call) hashtag feed with, or null if it shouldn't.
 *
 * Exists so the routing rule has ONE definition that both [TikTokSource] and the tests read. The
 * hashtag feed is the only non-walled route for keyword, hashtag and @user lookups, so the
 * "every lookup has a working route" invariant is only checkable if this is visible here rather
 * than buried in a chain of `if`s in the caller.
 */
fun tikwmHashtagTerm(lookup: TikTokLookup, term: String): String? {
    val clean = tikwmCleanTerm(term)
    return when (lookup) {
        // A handle is very often also the tag people post it under — the only route left while
        // /api/user/posts is walled.
        TikTokLookup.KEYWORD, TikTokLookup.HASHTAG, TikTokLookup.USER -> clean.ifBlank { null }
        TikTokLookup.TRENDING -> TRENDING_FALLBACK_TAG
    }
}

/** Step 1 of a hashtag lookup: resolve the tag NAME to the numeric id the posts endpoint demands. */
fun tikwmChallengeInfoPath(term: String): String {
    val clean = tikwmCleanTerm(term)
    return "/api/challenge/info?challenge_name=" + URLEncoder.encode(clean, "UTF-8")
}

/** Step 2 of a hashtag lookup: the videos for a challenge id from [tikwmChallengeInfoPath]. */
fun tikwmChallengePostsPath(challengeId: String): String =
    "/api/challenge/posts?challenge_id=" + URLEncoder.encode(challengeId, "UTF-8") + "&count=$COUNT"

/** The tag a bare "trending" request falls back to when the region feed yields nothing. */
const val TRENDING_FALLBACK_TAG = "fyp"

/**
 * `/api/feed/list` rejects a request with no region. "us" is used rather than the user's own
 * country because it is the one region certain to be populated — an anonymous client has no
 * personalised feed to lose by not matching its own locale.
 */
private const val TRENDING_REGION = "us"

private const val COUNT = 30

/**
 * Turns a raw transport failure into something a person can act on.
 *
 * The message this replaces said *"your network may block www.tikwm.com"* for **every** failure,
 * including the 403 the owner actually hit — sending them to look at their phone and their
 * connection when the cause was the resolver's own bot protection, reachable perfectly well. Same
 * defect class as v1.11.3's player screen: the app knew more than it said.
 *
 * A blocked network and a refused request are distinguishable, so they are distinguished: a real
 * block surfaces as `UnknownHostException` / a connect failure, never as an HTTP status.
 */
fun tikTokFailureMessage(failure: String): String = when {
    failure.contains("403") || failure.contains("429") -> BLOCKED_BY_RESOLVER
    isResolverRateLimitReason(failure) -> RATE_LIMITED
    failure.contains("UnknownHost", ignoreCase = true) ||
        failure.contains("ConnectException", ignoreCase = true) ||
        failure.contains("Timeout", ignoreCase = true) -> NETWORK_UNREACHABLE
    else -> "The TikTok service couldn't answer.\n\nReason: $failure\n\n" +
        "Trending, #hashtags and pasted video links use different endpoints and may still work."
}

/** tikwm's free tier answers too-fast calls with `{"code":-1,"msg":"Free Api Limit..."}`. */
private fun isResolverRateLimitReason(failure: String): Boolean =
    failure.contains("Free Api Limit", ignoreCase = true) || failure.contains("rate limit", ignoreCase = true)

private const val BLOCKED_BY_RESOLVER =
    "TikTok keyword search is blocked right now.\n\n" +
        "The free TikTok service started refusing automated requests (it answers with a browser " +
        "check). This is not your phone, your connection, or the app — it fails the same way on " +
        "every network.\n\n" +
        "What still works: trending, #hashtags, and pasting a TikTok/Facebook/Instagram link to " +
        "play and download it. Try searching a #hashtag instead."

private const val RATE_LIMITED =
    "Too many requests in a moment — the free TikTok service allows about one per second.\n\n" +
        "Wait a couple of seconds and try again."

private const val NETWORK_UNREACHABLE =
    "Couldn't reach the TikTok service.\n\n" +
        "This one does look like a connection problem: check your internet, and if you are on a " +
        "VPN try turning it off."

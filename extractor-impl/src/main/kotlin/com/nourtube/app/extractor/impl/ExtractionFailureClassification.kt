package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.NetworkFailureKind
import com.nourtube.app.core.common.classifyTransportFailure
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException

/**
 * Maps NewPipeExtractor's exception vocabulary onto the app-wide [NetworkFailureKind].
 *
 * ## The measurement this encodes
 *
 * With the owner's device-level VPN up (exit `178.105.208.231`, Hetzner, Germany), YouTube's
 * InnerTube `player` endpoint answered — through the tunnel, measured on the phone:
 *
 * ```
 * HTTP 200
 * "status": "LOGIN_REQUIRED"
 * "reason": "Sign in to confirm that you're not a bot"
 * ```
 *
 * NewPipeExtractor v0.26.3 turns that into [SignInConfirmNotBotException]. Its place in the type
 * hierarchy is the whole bug: it extends `ParsingException`, which extends [ExtractionException] —
 * it is **not** a [ContentNotAvailableException]. The old `videoDetailsErrorMessage` tested for
 * [ContentNotAvailableException] first and [ExtractionException] second, so the bot verdict fell
 * into the second bucket and printed *"YouTube didn't answer with the details this time. Tap to try
 * again."* for a failure that no amount of trying again can clear.
 *
 * ## Why the order of these checks matters
 *
 * [classifyTransportFailure] is consulted **before** the general [ExtractionException] case and
 * **after** the specific ones. NewPipeExtractor routinely wraps a socket failure in an
 * [ExtractionException] — fetching YouTube's player JavaScript for `nsig` is a multi-megabyte
 * download, and a slow tunnel times it out — so testing `is ExtractionException` first would label
 * every VPN-induced timeout a parsing bug and tell the user to retry rather than to change server.
 */
fun classifyExtractionFailure(error: Throwable): NetworkFailureKind = when {
    // Specific YouTube verdicts first: these are answers, not transport trouble.
    error is SignInConfirmNotBotException -> NetworkFailureKind.VPN_IP_REJECTED
    error is ReCaptchaException -> NetworkFailureKind.RATE_LIMITED
    error is ContentNotAvailableException && looksLikeBotChallenge(error.message) ->
        NetworkFailureKind.VPN_IP_REJECTED
    error is ContentNotAvailableException -> NetworkFailureKind.CONTENT_UNAVAILABLE

    // Then anything network-shaped anywhere in the cause chain, including inside an
    // ExtractionException. See the class doc for why this precedes the case below.
    else -> classifyTransportFailure(error)
        ?: if (error is ExtractionException) NetworkFailureKind.EXTRACTION_FAILED else NetworkFailureKind.UNKNOWN
}

/**
 * A safety net for the day NewPipeExtractor's own detection stops firing.
 *
 * NewPipeExtractor recognises the bot challenge by testing whether YouTube's `reason` string
 * contains the **English** substring `"a bot"`. Today that always matches, because
 * `NewPipeInitializer` calls the one-argument `NewPipe.init(...)` and NewPipeExtractor's
 * `Localization.DEFAULT` is `en`/`GB` — verified in the shipped jar's bytecode, and verified live:
 * with `hl=en-GB` YouTube replied `"Sign in to confirm that you're not a bot"`.
 *
 * It is one line away from silently breaking. The same request through the same tunnel returned:
 *
 * ```
 * hl=ar  ->  "يُرجى تسجيل الدخول لتأكيد أنّك لست روبوت دردشة"
 * (no hl, German exit)  ->  "Melde dich an, damit wir sehen, dass du kein Bot bist"
 * ```
 *
 * Neither contains `"a bot"`. If this app ever localizes the extractor — a very natural thing to do
 * in an app with a full Arabic translation — NewPipeExtractor would stop throwing
 * [SignInConfirmNotBotException], start throwing a plain [ContentNotAvailableException], and every
 * VPN rejection would quietly go back to reading *"it may be private, removed, or blocked in your
 * region"*. This check keeps the right message attached to the right cause through that change,
 * using the tokens actually observed rather than a guess.
 */
private fun looksLikeBotChallenge(message: String?): Boolean {
    val text = message?.lowercase() ?: return false
    return BOT_CHALLENGE_TOKENS.any { text.contains(it) }
}

/**
 * Tokens observed in YouTube's own bot-challenge `reason` across locales. Deliberately short and
 * distinctive: `"bot"` alone would match ordinary words ("both", "bottom"), so each entry keeps
 * enough context to stay specific.
 */
private val BOT_CHALLENGE_TOKENS = listOf(
    "a bot", // en: "Sign in to confirm that you're not a bot"
    "kein bot", // de: "…dass du kein Bot bist"
    "روبوت", // ar: "…أنّك لست روبوت دردشة"
    "not a robot",
)

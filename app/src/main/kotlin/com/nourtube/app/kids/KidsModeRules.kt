package com.nourtube.app.kids

import java.security.MessageDigest

/**
 * Kids mode — the "give the phone to a child" state.
 *
 * The owner hands NourTube to family and friends through the shared and plus builds. In kids mode
 * the browser, Live TV, Links & Shared and every settings screen disappear, and leaving requires the
 * parent's PIN.
 *
 * ## Honest about what this is
 *
 * It is a **local convenience lock, not a security boundary.** The PIN is stored hashed so it is not
 * readable in preferences, but anyone who can clear the app's data or reinstall it leaves kids mode.
 * That is worth stating plainly: a parent should know they are relying on a child not knowing to do
 * that, rather than on the device stopping them.
 *
 * ## The default is closed
 *
 * [isRouteAllowedInKidsMode] answers **false** for anything it does not recognise, so a screen added
 * in a future release cannot quietly become reachable by a child. That is the direction it is safe
 * to be wrong in: the cost of a wrongly-blocked screen is a complaint, the cost of a wrongly-allowed
 * one is a child in the open internet.
 */

/** Routes a child may reach. Everything else — including anything new — is blocked. */
private val KIDS_ALLOWED_ROUTE_PREFIXES = listOf(
    "home",
    "subscriptions",
    "library",
    "player/",
    "channel/",
    "watched",
    "watchLater",
    "liked",
    "playlists",
    "playlist/",
    "history",
    "search",
    "downloads",
)

/**
 * Whether [route] is reachable in kids mode.
 *
 * Matched on prefix because several routes carry arguments (`player/{videoId}`), and unknown routes
 * are refused — see the class doc on why the default is closed.
 */
fun isRouteAllowedInKidsMode(route: String): Boolean {
    val clean = route.substringBefore('?').trim()
    if (clean.isEmpty()) return false
    return KIDS_ALLOWED_ROUTE_PREFIXES.any { prefix ->
        if (prefix.endsWith("/")) clean.startsWith(prefix) else clean == prefix
    }
}

/** The bottom-bar tabs a child sees: the app's normal tabs, minus everything blocked. */
fun kidsModeTabs(allTabs: List<String>): List<String> = allTabs.filter(::isRouteAllowedInKidsMode)

/** Whether [pin] is an acceptable PIN: 4–8 digits. */
fun isValidKidsPin(pin: String): Boolean = pin.length in 4..8 && pin.all { it.isDigit() }

/**
 * The stored form of [pin].
 *
 * SHA-256 with a fixed application salt. **Not** a password-hashing function: a 4-digit PIN has ten
 * thousand possibilities and no amount of hashing makes that brute-force-proof against someone with
 * the device and the will. It is here so the PIN is not sitting in plain text in a preferences file
 * that any file manager can open — which is the realistic threat from a curious child, and the one
 * this feature is actually for.
 */
fun hashKidsPin(pin: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest("$PIN_SALT$pin".toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

/** Whether [pin] matches [storedHash]. A missing or blank stored hash never verifies. */
fun verifyKidsPin(pin: String, storedHash: String?): Boolean {
    if (storedHash.isNullOrBlank()) return false
    if (!isValidKidsPin(pin)) return false
    return hashKidsPin(pin) == storedHash
}

private const val PIN_SALT = "nourtube-kids-v1:"

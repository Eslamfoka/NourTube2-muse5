package com.nourtube.app.iptv

/**
 * The `personal` build ships **no** bundled IPTV line — the owner signs in with their own, and can
 * sign out and switch accounts as before.
 *
 * The `shared` flavour replaces this file with one carrying a pre-configured account (see
 * `app/src/shared/.../BundledIptvAccount.kt`, which also documents why those credentials can't be
 * kept secret). Same object, same API, so nothing outside this file needs to know which build it's in.
 */
object BundledIptvAccount {
    fun credentialsOrNull(): IptvCredentials? = null
    val isPreconfigured: Boolean = false
}

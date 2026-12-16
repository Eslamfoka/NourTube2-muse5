package com.nourtube.app.iptv

/**
 * NourTube **Plus** ships **no** IPTV line: its users sign in with their own subscription, exactly
 * as the owner does in the personal build. That is the entire point of the flavour — everything the
 * shared build can do, for people who already pay for their own service.
 *
 * The consequence worth stating: because there is no bundled account, the normal login screen,
 * sign-out and account-switching controls are all live here (they are hidden only in `shared`,
 * where signing out would strand the user with no way back in).
 *
 * This is *not* the owner's build, though it looks like one from here — see
 * [com.nourtube.app.BuildAudience], which is what anything owner-only must check instead.
 */
object BundledIptvAccount {
    fun credentialsOrNull(): IptvCredentials? = null
    val isPreconfigured: Boolean = false
}

package com.nourtube.app

/**
 * NourTube **Plus**: a hand-out build like `shared`, but for people who have their own IPTV
 * subscription rather than using the owner's.
 *
 * This is the flavour that forced [isOwnerBuild] to exist separately from
 * `BundledIptvAccount.isPreconfigured` — see the shared flavour's copy of this file. Plus has no
 * bundled line, so the old "no bundled account means it's the owner's build" shortcut would have
 * shown Plus users the admin dashboard.
 */
object BuildAudience {
    const val ID: String = "plus"
    val isOwnerBuild: Boolean = false
}

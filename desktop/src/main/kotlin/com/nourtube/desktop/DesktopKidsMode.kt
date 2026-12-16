package com.nourtube.desktop

import com.nourtube.app.feature.browse.allowedKidsChannelIds
import com.nourtube.app.kids.isRouteAllowedInKidsMode

/**
 * Kids mode on the desktop.
 *
 * Every rule here comes from the phone's own `KidsModeRules.kt` and `KidsFeedFilter.kt`, compiled
 * from that source rather than reimplemented — including the 38-channel allowlist. A safety list
 * that exists in two copies drifts, and the drift would be silent in the worst possible direction:
 * a channel the parent switched off on the phone quietly staying watchable on the PC.
 *
 * ## Honest about what this is
 *
 * Carried over verbatim from the phone, because it is just as true here: this is a **local
 * convenience lock, not a security boundary.** The PIN is stored hashed so it is not sitting in
 * plain text in `~/.nourtube-desktop/state.json`, but anyone who can delete that file leaves kids
 * mode. On a PC that is, if anything, easier than on a phone. A parent should know they are relying
 * on a child not knowing to do that.
 */
object DesktopKidsMode {

    /**
     * The destinations a child may reach.
     *
     * [Dest] is the desktop's navigation; the phone navigates by route string. Rather than write a
     * second allowlist, each destination is given the phone's own route name and asked
     * [isRouteAllowedInKidsMode]. That keeps the rule **default-closed** across platforms: a
     * destination added later — here or on the phone — is refused until someone deliberately names
     * it, which is the direction it is safe to be wrong in.
     */
    fun allowedDestinations(all: List<Dest>): List<Dest> =
        all.filter { isRouteAllowedInKidsMode(kidsRouteName(it)) }

    /** The approved channel URLs currently switched on, given what the parent disabled. */
    fun allowedChannelIds(disabledChannelIds: Set<String>): Set<String> =
        allowedKidsChannelIds(disabledChannelIds)
}

/**
 * The phone route each desktop destination corresponds to.
 *
 * Only the three the phone actually allows get a matching name; everything else is given its own
 * name and is refused by the shared rule, which is exactly what the phone does with Live TV, the
 * browser and settings.
 */
fun kidsRouteName(dest: Dest): String = when (dest) {
    Dest.YouTube -> "home"
    Dest.Library -> "library"
    Dest.Downloads -> "downloads"
    Dest.LiveTv -> "liveTv"
    Dest.Movies -> "movies"
    Dest.Series -> "series"
    Dest.TikTok -> "tiktok"
    Dest.Football -> "football"
    Dest.Vpn -> "vpn"
    Dest.Browser -> "browser"
    Dest.QrShare -> "qrShare"
    Dest.Settings -> "settings"
}

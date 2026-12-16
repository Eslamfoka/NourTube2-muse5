package com.nourtube.app

/**
 * Who this build is for — the owner, or someone the owner handed it to.
 *
 * ### Why this is not `BundledIptvAccount.isPreconfigured`
 *
 * That flag used to answer both questions at once, because with two flavours the answers happened to
 * coincide: the build with a bundled IPTV line was also the build the owner gave away. **NourTube
 * Plus broke that.** Plus is a hand-out build with *no* bundled line (its users sign in with their
 * own IPTV subscription), so inferring "is this the owner's copy?" from "does it auto-login?" would
 * have quietly handed Plus users the owner's admin dashboard — and stopped Plus from reporting the
 * anonymous usage the other hand-out builds report.
 *
 * So the two questions are now asked separately, and each caller uses the one it actually means:
 *
 *  - **[isOwnerBuild]** — may this build read the dashboard, and must it stay out of the usage
 *    counts? True in `personal` only.
 *  - **`BundledIptvAccount.isPreconfigured`** — does this build sign into IPTV by itself and hide
 *    the login controls? True in `shared` only.
 */
object BuildAudience {
    /** Reported with feedback so the owner can tell which build a report came from. */
    const val ID: String = "shared"

    val isOwnerBuild: Boolean = false
}

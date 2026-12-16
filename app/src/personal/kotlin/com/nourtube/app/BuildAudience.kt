package com.nourtube.app

/**
 * Who this build is for. See the shared flavour's copy for the full explanation of why this exists
 * separately from `BundledIptvAccount.isPreconfigured`.
 */
object BuildAudience {
    const val ID: String = "personal"
    val isOwnerBuild: Boolean = true
}

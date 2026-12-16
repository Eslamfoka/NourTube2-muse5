package com.nourtube.app.iptv

/**
 * Muse 5: the **shared** build ships **no** IPTV line in this copy.
 *
 * The original repo carried the owner's shared line XOR-obfuscated in this file; the repo is
 * public now, so that line must be treated as public and rotated by the provider. Until a new
 * line is provided through CI secrets (never committed source), this build behaves like
 * `plus`: no preconfigured account, and the normal login / sign-out / switch-account controls
 * stay live.
 */
object BundledIptvAccount {
    fun credentialsOrNull(): IptvCredentials? = null
    val isPreconfigured: Boolean = false
}

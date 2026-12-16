package com.nourtube.app.iptv

/**
 * The IPTV line the **shared** build ships with, so the people the owner gives it to never see a
 * sign-in screen (R27, owner's request). The `personal` build has its own copy of this file
 * returning null, so it keeps the normal login.
 *
 * ---
 *
 * **These credentials are not secret, and cannot be made secret.**
 *
 * Anything an app must send to a server has to be recoverable from the app. R8 obfuscation, string
 * encryption and native storage all raise the effort of extracting this from minutes to somewhat
 * more than minutes; none of them prevent it. Treat this line as public from the moment an APK
 * carrying it leaves the owner's hands.
 *
 * The owner was told this explicitly and asked to proceed. The protections that actually work are
 * account-side, not code-side:
 *
 *  - a **separate line** for the shared build, so a leak never touches the owner's own subscription;
 *  - asking the provider for a line that **cannot change its own password**, which removes the
 *    specific attack the owner was worried about (someone extracting it and locking them out);
 *  - a proxy the owner controls holding the credentials server-side — real protection, but needs a
 *    server.
 *
 * The obfuscation below is deliberate but honest about its limits: it keeps the strings out of a
 * plain `strings`/grep of the APK, which stops the laziest extraction and nothing more.
 */
object BundledIptvAccount {

    /**
     * The pre-configured line, or null when this build ships without one.
     *
     * Assembled at runtime from [deobfuscate] rather than written as literals so the values don't
     * appear verbatim in the APK's string pool. See the class note: this is a speed bump, not a lock.
     */
    fun credentialsOrNull(): IptvCredentials? = IptvCredentials(
        serverUrl = deobfuscate(SERVER),
        username = deobfuscate(USER),
        password = deobfuscate(PASS),
    )

    /** Whether this build signs in by itself and hides the login/logout controls entirely. */
    val isPreconfigured: Boolean = true

    // XOR'd with KEY, byte by byte. Reversible by anyone reading this file — which is the point of
    // saying so plainly rather than implying the values are protected.
    private const val KEY: Int = 0x5A

    private val SERVER = byteArrayOf(
        0x32, 0x2e, 0x2e, 0x2a, 0x60, 0x75, 0x75, 0x34, 0x2c, 0x68, 0x3f, 0x3d, 0x23, 0x74, 0x39, 0x35, 0x37,
    )
    private val USER = byteArrayOf(0x2f, 0x33, 0x6b, 0x6f, 0x69, 0x6f, 0x69, 0x6a, 0x6a)
    private val PASS = byteArrayOf(0x2f, 0x33, 0x68, 0x6f, 0x6c, 0x62, 0x6a, 0x62, 0x6d)

    private fun deobfuscate(bytes: ByteArray): String =
        String(ByteArray(bytes.size) { (bytes[it].toInt() xor KEY).toByte() }, Charsets.US_ASCII)
}

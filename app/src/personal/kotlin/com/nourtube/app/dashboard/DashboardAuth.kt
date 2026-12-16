package com.nourtube.app.dashboard

/**
 * The login the **owner's** build uses to read the dashboard — present only in the `personal`
 * flavour, which the owner never distributes.
 *
 * Reading the dashboard requires signing in as this account (Firebase Email/Password); the Firestore
 * rules allow reads only for its uid, so a keyless request — including one from someone who
 * extracted the public API key — is denied. Writes from the Shared build stay anonymous and are
 * unaffected.
 *
 * These credentials sit only in the owner's own APK, so unlike the Shared build's IPTV line they are
 * genuinely private in practice. The password is still XOR-obfuscated to keep it out of a plain
 * `strings` dump — a speed bump, not a vault, same honest footing as [BundledIptvAccount].
 *
 * The account is a dedicated Firebase Auth email/password identity — NOT the owner's Google
 * password. Email `eslamkwit22@gmail.com`, uid `pUC0AYzh1nRFhSF3xA9EEIUIvat2`.
 */
object DashboardAuth {
    val credentials: DashboardCredentials = DashboardCredentials(
        email = "eslamkwit22@gmail.com",
        password = deob(byteArrayOf(
            0x14, 0x35, 0x2f, 0x28, 0x1e, 0x3b, 0x29, 0x32, 0x77, 0x0c, 0x12, 0x68, 0x38,
            0x39, 0x2c, 0x03, 0x39, 0x0f, 0x15, 0x3c, 0x68, 0x1e, 0x2e, 0x77, 0x18,
        )),
    )

    private fun deob(bytes: ByteArray): String =
        String(ByteArray(bytes.size) { (bytes[it].toInt() xor 0x5A).toByte() }, Charsets.US_ASCII)
}

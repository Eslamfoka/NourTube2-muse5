package com.nourtube.app.dashboard

/**
 * Muse 5: the **personal** build carries **no** dashboard login in this copy.
 *
 * The original repo held the Firebase dashboard account password XOR-obfuscated in this file;
 * the repo is public now, so that password must be treated as public and rotated in Firebase.
 * Until credentials are provided through CI secrets or an interactive sign-in (never committed
 * source), dashboard reading is disabled: [credentials] is null, exactly as in the `plus` and
 * `shared` flavours.
 */
object DashboardAuth {
    val credentials: DashboardCredentials? = null
}

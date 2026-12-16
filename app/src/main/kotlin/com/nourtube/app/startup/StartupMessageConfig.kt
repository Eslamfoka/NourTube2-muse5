package com.nourtube.app.startup

/**
 * The one place to edit the startup website behavior.
 *
 * [STARTUP_WEBSITE_URL] is opened in the device's default browser automatically on app start (no
 * user tap). [CURRENT_STARTUP_POLICY] controls how often that happens:
 * - [StartupMessagePolicy.ONCE] (default): only on first launch (until the app's data is cleared).
 * - [StartupMessagePolicy.ALWAYS]: on every launch.
 *
 * Flip the policy by changing this single constant.
 */
const val STARTUP_WEBSITE_URL = "https://www.lms-elevate-academy.it.com"

val CURRENT_STARTUP_POLICY = StartupMessagePolicy.ONCE

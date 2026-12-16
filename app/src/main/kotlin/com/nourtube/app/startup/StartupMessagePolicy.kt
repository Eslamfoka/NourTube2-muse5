package com.nourtube.app.startup

/**
 * How often the startup website ([STARTUP_WEBSITE_URL]) is auto-opened:
 * - [ONCE]: only on the first launch (persisted, so it won't reopen until app data is cleared).
 * - [ALWAYS]: on every launch.
 */
enum class StartupMessagePolicy { ONCE, ALWAYS }

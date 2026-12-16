package com.nourtube.app.dashboard

/**
 * The Shared build never reads the dashboard (it only reports, anonymously), so it carries no
 * dashboard login at all. The `personal` flavour replaces this file with one holding the owner's
 * Firebase Auth credentials. Same object, same API — [credentials] is simply null here.
 */
object DashboardAuth {
    val credentials: DashboardCredentials? = null
}

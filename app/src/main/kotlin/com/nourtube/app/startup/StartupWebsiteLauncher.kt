package com.nourtube.app.startup

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Auto-opens the startup website ([STARTUP_WEBSITE_URL]) in the device's default browser when the
 * app starts -- no user tap, no dialog. Rendered once at the top of the app (see `NourTubeApp`), it
 * reacts to [StartupMessageViewModel.shouldOpenWebsite]: the moment that resolves to `true` it fires
 * an implicit [Intent.ACTION_VIEW] and records the open via [StartupMessageViewModel.markOpened].
 *
 * How often it opens is controlled entirely by [CURRENT_STARTUP_POLICY]
 * ([StartupMessagePolicy.ONCE] = first launch only, [StartupMessagePolicy.ALWAYS] = every launch) --
 * this composable is policy-agnostic, it just opens whenever told to.
 *
 * (Replaces the old attribution dialog + its phone-dial contact behavior.)
 */
@Composable
fun StartupWebsiteLauncher(viewModel: StartupMessageViewModel = hiltViewModel()) {
    val shouldOpen by viewModel.shouldOpenWebsite.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Keyed on shouldOpen: `null` (unresolved) and `false` are no-ops; a single transition to `true`
    // opens the browser once and marks it opened (which, under ONCE, flips shouldOpen to false so
    // this can't re-fire; under ALWAYS it stays true but the key doesn't change, so it still opens
    // just once per launch).
    LaunchedEffect(shouldOpen) {
        if (shouldOpen == true) {
            openWebsite(context, STARTUP_WEBSITE_URL)
            viewModel.markOpened()
        }
    }
}

/**
 * Fires an implicit [Intent.ACTION_VIEW] for [url]. `FLAG_ACTIVITY_NEW_TASK` keeps it safe even if
 * [context] isn't an Activity; a missing browser (rare, but real on bare AOSP / some TV builds) is
 * caught and surfaced as a Toast rather than crashing the app on its very first frame.
 */
private fun openWebsite(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "No browser app found to open the website", Toast.LENGTH_SHORT).show()
    }
}

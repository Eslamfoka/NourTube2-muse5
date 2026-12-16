package com.nourtube.app.feature.downloads.favorites

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.nourtube.app.feature.downloads.R
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * "Save to favorites (NourTube)" in the share sheet. Invisible: it saves the link, shows a short
 * message and closes, so the user stays in the app they shared from. The link is read in the
 * background ([FavoriteReadWorker]).
 */
@AndroidEntryPoint
class FavoriteShareActivity : ComponentActivity() {

    @Inject lateinit var favorites: Favorites

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val text = intent?.takeIf { it.action == Intent.ACTION_SEND }?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val message = when (favorites.addUrl(text)) {
                AddResult.ADDED -> R.string.fav_saving
                AddResult.ALREADY -> R.string.fav_already
                AddResult.INVALID -> R.string.ytdl_err_unsupported
            }
            // Application context: it carries the app's chosen language (AppLocaleWrapper).
            Toast.makeText(applicationContext, applicationContext.getString(message), Toast.LENGTH_SHORT).show()
        }
        finish()
    }
}

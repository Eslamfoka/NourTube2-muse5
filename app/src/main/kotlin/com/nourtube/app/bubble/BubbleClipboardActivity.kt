package com.nourtube.app.bubble

import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.nourtube.app.R
import com.nourtube.app.feature.downloads.ytdlp.extractFirstUrl

/**
 * Invisible screen opened by the floating bubble. It reads the clipboard once it has window
 * focus (Android 10+ allows clipboard reads only then), passes a link on to the
 * Download-from-a-link screen through the same `.LinkDownloadShare` entry the share sheet uses,
 * and closes.
 */
class BubbleClipboardActivity : Activity() {

    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handled = savedInstanceState != null
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || handled) return
        handled = true
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        val url = extractFirstUrl(text)
        if (url == null) {
            Toast.makeText(applicationContext, getString(R.string.bubble_no_link), Toast.LENGTH_LONG).show()
        } else {
            startActivity(
                Intent(Intent.ACTION_SEND)
                    .setClassName(packageName, LINK_DOWNLOAD_ENTRY)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, url)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        finish()
        overridePendingTransition(0, 0)
    }

    private companion object {
        /** The activity-alias declared in the manifest. Its class name has no flavour/debug suffix. */
        const val LINK_DOWNLOAD_ENTRY = "com.nourtube.app.LinkDownloadShare"
    }
}

package com.nourtube.app.core.ui.voice

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.stringResource
import com.nourtube.app.core.ui.R

/**
 * Voice search — a mic button for any search field in the app.
 *
 * ## Built around a constraint, for the third time
 *
 * Android's speech recognition is normally supplied by the Google app, part of the Play Services
 * family, and **the owner's Huawei has none**. That same fact already decided the QR scanner (ZXing,
 * not ML Kit) and Cast to TV (DLNA, not Chromecast). Rather than assume a recognizer exists, this
 * asks — [isVoiceSearchAvailable] — and when there is none it says what *does* work on that phone:
 * the keyboard's own mic button, which types into the very same field.
 *
 * Firing the intent blindly would throw `ActivityNotFoundException` on such a device, so the check
 * is not a nicety.
 *
 * ## Privacy
 *
 * Recognition runs in the **system's** recognizer, under its own UI and its own permission: this
 * code opens no `AudioRecord`, requests no permission, and receives only the finished text.
 *
 * Note for accuracy: the app manifest *does* already declare `RECORD_AUDIO`, for the pre-existing
 * screen-recording feature. Voice search neither needs nor uses it — worth stating plainly, since
 * "this feature adds no microphone access" and "the app has no microphone access" are different
 * claims and only the first is true.
 */

/**
 * The BCP-47 tag to ask the recognizer for, given the app's UI language, or null to let the device
 * decide.
 *
 * Arabic maps to `ar-EG` rather than bare `ar`: recognizers want a region, and Egyptian is the
 * owner's own dialect — the difference between usable dictation and noise.
 */
fun voiceSearchLanguageTag(uiLanguage: String): String? = when (uiLanguage.lowercase()) {
    "ar" -> "ar-EG"
    "en" -> "en-US"
    else -> null
}

/**
 * The query to run from a recognizer's candidate list (best first), or null when there is nothing
 * worth searching for.
 *
 * Blank candidates are skipped rather than accepted: some recognizers return an empty first result,
 * and searching for "" would wipe the screen the user was looking at and read as a bug.
 */
fun bestVoiceResult(results: List<String>?): String? =
    results?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }

/**
 * Shown when the device has no recognizer at all. Names the thing that still works there.
 *
 * A string resource id rather than a finished sentence, so the hint follows the app language the
 * same way the button beside it does.
 */
val VOICE_SEARCH_UNAVAILABLE_HINT: Int = R.string.cui_voice_unavailable

/** Whether anything on this device can handle a speech-recognition request. */
fun isVoiceSearchAvailable(context: Context): Boolean = runCatching {
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    @Suppress("DEPRECATION")
    context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
}.getOrDefault(false)

/**
 * A mic button that fills [onResult] with what the user said.
 *
 * [uiLanguage] is the app's current language (`"ar"` / `"en"`), used to ask the recognizer for the
 * right one. On a device with no recognizer the button still appears but explains itself when
 * tapped — a hidden button would leave the owner wondering whether the feature shipped at all.
 */
@Composable
fun VoiceSearchButton(
    uiLanguage: String,
    onResult: (String) -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null,
) {
    val context = LocalContext.current
    var showUnavailable by remember { mutableStateOf(false) }
    val available = remember(context) { isVoiceSearchAvailable(context) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        bestVoiceResult(spoken)?.let(onResult)
    }

    IconButton(
        onClick = {
            if (!available) {
                showUnavailable = true
                return@IconButton
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                voiceSearchLanguageTag(uiLanguage)?.let { putExtra(RecognizerIntent.EXTRA_LANGUAGE, it) }
                putExtra(RecognizerIntent.EXTRA_PROMPT, context.getString(R.string.cui_voice_prompt))
            }
            // Even with the availability check, a recognizer can be uninstalled between the check
            // and the tap. Swallowing that is better than crashing a search screen.
            runCatching { launcher.launch(intent) }.onFailure { showUnavailable = true }
        },
        modifier = modifier,
    ) {
        Icon(
            Icons.Filled.Mic,
            contentDescription = stringResource(R.string.cui_voice_search),
            tint = tint ?: MaterialTheme.colorScheme.onSurface,
        )
    }

    if (showUnavailable) {
        AlertDialog(
            onDismissRequest = { showUnavailable = false },
            title = { Text(stringResource(R.string.cui_voice_search)) },
            text = { Text(stringResource(VOICE_SEARCH_UNAVAILABLE_HINT)) },
            confirmButton = {
                TextButton(onClick = { showUnavailable = false }) { Text(stringResource(R.string.cui_ok)) }
            },
        )
    }
}

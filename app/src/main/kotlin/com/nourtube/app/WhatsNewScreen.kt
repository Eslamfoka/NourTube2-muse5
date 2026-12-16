package com.nourtube.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * The "What's new" screen (owner request, Round 30): shown ONCE after each update installs — when
 * the running versionCode is newer than the last one the app marked seen — listing this build's
 * changes (the `whats_new_items` string array, updated per build that ships user-facing changes;
 * an empty array never shows the screen). Fresh installs don't see it — the first-run
 * [WelcomeScreen] already covers them, and both paths stamp the same seen-version key.
 */
@Composable
fun WhatsNewScreen(items: List<String>, onDone: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(48.dp))
        Text(
            text = stringResource(R.string.whats_new_title),
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(24.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items.forEach { item ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "•",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(end = 10.dp),
                    )
                    Text(
                        text = item,
                        color = MaterialTheme.colorScheme.onBackground,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.whats_new_ok))
        }
        Spacer(Modifier.height(24.dp))
    }
}

/**
 * Whether to show What's-new at launch (pure, unit-tested). Round 32 fix: the first build WITH the
 * feature used to be skipped, because "never stamped" (0) was read as "fresh install". A stamp of 0
 * is a fresh install only when nothing says this install existed before: no welcome flag and no
 * update since first install. Existing users upgrading into the feature (welcome already seen, or
 * the package was updated after first install) now see it once with the current build's list.
 */
fun shouldShowWhatsNew(
    lastSeenVersion: Int,
    currentVersionCode: Int,
    hasItems: Boolean,
    welcomeAlreadyShown: Boolean,
    updatedSinceFirstInstall: Boolean,
): Boolean {
    if (!hasItems || lastSeenVersion >= currentVersionCode) return false
    if (lastSeenVersion > 0) return true
    return welcomeAlreadyShown || updatedSinceFirstInstall
}

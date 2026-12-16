package com.nourtube.app.onboarding

import android.accounts.AccountManager
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R
import androidx.compose.ui.platform.LocalContext

/**
 * First-launch screen shown while [com.nourtube.app.AppShellViewModel.profile] is `null`: a Google
 * account picker button, a manual-name fallback, and a "Skip" option. NewPipeExtractor can't
 * authenticate anything server-side -- this only establishes a local display name/avatar-initial,
 * never a real Google session.
 */
@Composable
fun OnboardingScreen(viewModel: OnboardingViewModel = hiltViewModel()) {
    var manualName by remember { mutableStateOf("") }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val email = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        if (result.resultCode == Activity.RESULT_OK && email != null) {
            viewModel.completeSignIn(displayName = email.substringBefore("@"), email = email)
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            // Resolved here rather than with stringResource: the message is raised from a click
            // handler, which is not composable. The Activity context carries the app's language.
            val context = LocalContext.current
            Text(text = stringResource(R.string.onboarding_title), style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = {
                    // newChooseAccountIntent is deprecated in favor of AccountManager's newer
                    // credential APIs, but those require Google Play Services setup this app
                    // doesn't otherwise depend on; the deprecated picker is a single self-contained
                    // intent that degrades gracefully (falls back to the manual field) on devices
                    // without a Google account app -- see the runCatching guard below.
                    @Suppress("DEPRECATION")
                    val intent = AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)
                    runCatching { launcher.launch(intent) }.onFailure {
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar(context.getString(R.string.onboarding_no_picker))
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.onboarding_google))
            }
            Spacer(modifier = Modifier.height(32.dp))
            OutlinedTextField(
                value = manualName,
                onValueChange = { manualName = it },
                label = { Text(stringResource(R.string.onboarding_your_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = {
                    val trimmedName = manualName.trim()
                    if (trimmedName.isNotEmpty()) {
                        viewModel.completeSignIn(displayName = trimmedName, email = null)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.onboarding_continue))
            }
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(
                onClick = { viewModel.skip() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.onboarding_skip))
            }
        }
    }
}

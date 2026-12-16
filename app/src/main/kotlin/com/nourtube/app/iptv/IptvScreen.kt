package com.nourtube.app.iptv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R
import com.nourtube.app.core.ui.text.UiText
import com.nourtube.app.core.ui.text.asString

/**
 * The IPTV login form (Nova redesign T10 re-skin) + the parental-lock button/dialog. The old
 * TabRow-based logged-in browser that used to live here is gone — the Live TV tab now lands on
 * [IptvHomeScreen], and browsing happens in [IptvBrowseScreen].
 */
@Composable
fun IptvLoginForm(vm: IptvViewModel) {
    val isLoggingIn by vm.isLoggingIn.collectAsStateWithLifecycle()
    val loginError by vm.loginError.collectAsStateWithLifecycle()
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    IptvGradientBackground {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Round 13: the login is the section's first impression — a welcoming frosted card
            // instead of bare fields floating on the gradient. Same fields, same behavior.
            IptvFrostedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
            NourTubeLogo()
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.iptv_sign_in_title),
                color = IptvPalette.TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(20.dp))
            IptvLoginField(server, { server = it }, stringResource(R.string.iptv_field_server))
            Spacer(Modifier.height(8.dp))
            IptvLoginField(username, { username = it }, stringResource(R.string.iptv_field_username))
            Spacer(Modifier.height(8.dp))
            IptvLoginField(
                password, { password = it }, stringResource(R.string.iptv_field_password),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            Spacer(Modifier.height(20.dp))
            if (isLoggingIn) {
                CircularProgressIndicator(Modifier.size(28.dp), color = IptvPalette.AccentRed)
            } else {
                IptvPrimaryButton(
                    text = stringResource(R.string.iptv_login),
                    onClick = { vm.login(server, username, password) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            loginError?.let {
                Spacer(Modifier.height(8.dp))
                Text(it.asString(), color = MaterialTheme.colorScheme.error)
            }
                }
            }
        }
    }
}

@Composable
private fun IptvLoginField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation =
        androidx.compose.ui.text.input.VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, color = IptvPalette.TextSecondary) },
        singleLine = true,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = IptvPalette.TextPrimary,
            unfocusedTextColor = IptvPalette.TextPrimary,
            cursorColor = IptvPalette.AccentRed,
            focusedBorderColor = IptvPalette.AccentRed,
            unfocusedBorderColor = IptvPalette.CardWhite,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * Parental lock icon + its PIN dialog (Phase 6 slice, now living on the IPTV home top bar). Three
 * states, one icon: no PIN configured yet (tap to set one up), PIN set and locked (tap to enter it,
 * reveals is_adult movies for this session), PIN set and unlocked (tap to immediately re-lock).
 */
@Composable
internal fun ParentalLockButton(vm: IptvViewModel) {
    val pin by vm.parentalPin.collectAsStateWithLifecycle()
    val unlocked by vm.isAdultContentUnlocked.collectAsStateWithLifecycle()
    var showDialog by remember { mutableStateOf(false) }

    IconButton(
        onClick = {
            if (pin != null && unlocked) vm.lockAdultContent() else showDialog = true
        },
    ) {
        Icon(
            if (pin != null && unlocked) Icons.Filled.LockOpen else Icons.Filled.Lock,
            contentDescription = when {
                pin == null -> stringResource(R.string.iptv_parental_setup)
                unlocked -> stringResource(R.string.iptv_parental_lock_adult)
                else -> stringResource(R.string.iptv_parental_unlock_adult)
            },
            tint = IptvPalette.TextPrimary,
        )
    }

    if (showDialog) {
        ParentalPinDialog(vm = vm, isSettingUp = pin == null, onDismiss = { showDialog = false })
    }
}

@Composable
private fun ParentalPinDialog(vm: IptvViewModel, isSettingUp: Boolean, onDismiss: () -> Unit) {
    var pinInput by remember { mutableStateOf("") }
    val error by vm.parentalError.collectAsStateWithLifecycle()
    val unlocked by vm.isAdultContentUnlocked.collectAsStateWithLifecycle()

    // Close automatically once an unlock attempt actually succeeds.
    if (!isSettingUp && unlocked) {
        onDismiss()
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (isSettingUp) R.string.iptv_parental_set_pin_title else R.string.iptv_parental_enter_pin_title,
                ),
            )
        },
        text = {
            Column {
                Text(
                    if (isSettingUp) {
                        stringResource(R.string.iptv_parental_set_pin_body)
                    } else {
                        stringResource(R.string.iptv_parental_enter_pin_body)
                    },
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it.filter(Char::isDigit).take(8) },
                    label = { Text(stringResource(R.string.iptv_parental_pin_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = !isSettingUp && error != null,
                    supportingText = if (!isSettingUp && error != null) {
                        { Text(error?.asString().orEmpty()) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (isSettingUp) {
                        vm.setParentalPin(pinInput)
                        onDismiss()
                    } else {
                        vm.unlockAdultContent(pinInput)
                    }
                },
                enabled = pinInput.length >= 4,
            ) {
                Text(stringResource(if (isSettingUp) R.string.iptv_parental_set_pin else R.string.iptv_parental_unlock))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

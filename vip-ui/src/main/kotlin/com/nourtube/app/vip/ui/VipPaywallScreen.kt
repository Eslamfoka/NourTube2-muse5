package com.nourtube.app.vip.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext

@Composable
fun VipPaywallScreen(onDone: () -> Unit, viewModel: VipViewModel = hiltViewModel()) {
    var code by remember { mutableStateOf("") }
    val entitlement by viewModel.entitlement.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    // The Activity context, already wrapped in the app's chosen language (see AppLocaleWrapper).
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is VipUiEvent.Message -> snackbarHostState.showSnackbar(
                    event.arg?.let { context.getString(event.textRes, it) }
                        ?: context.getString(event.textRes),
                )
            }
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding).padding(16.dp)) {
            Text(stringResource(R.string.vip_unlock_title))
            Text(stringResource(R.string.vip_current_tier, entitlement.tier.toString()))
            OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text(stringResource(R.string.vip_promo_code)) })
            Button(onClick = { viewModel.redeemPromoCode(code) }) { Text(stringResource(R.string.vip_redeem)) }
            Button(onClick = onDone) { Text(stringResource(R.string.vip_close)) }
        }
    }
}

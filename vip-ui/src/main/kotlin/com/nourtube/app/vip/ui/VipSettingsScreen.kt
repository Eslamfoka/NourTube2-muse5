package com.nourtube.app.vip.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource

@Composable
fun VipSettingsScreen(viewModel: VipViewModel = hiltViewModel()) {
    val entitlement by viewModel.entitlement.collectAsStateWithLifecycle()

    Column(modifier = Modifier.padding(16.dp)) {
        Text(stringResource(R.string.vip_tier, entitlement.tier.toString()))
        Text(stringResource(R.string.vip_source, entitlement.source.toString()))
        Text(
            stringResource(
                R.string.vip_expires,
                entitlement.expiresAt?.toString() ?: stringResource(R.string.vip_expires_never),
            ),
        )
        Text(stringResource(R.string.vip_unlocked_features, entitlement.features.joinToString()))
    }
}

package com.nourtube.app.vip.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource

@Composable
fun LockedFeatureGate(
    unlocked: Boolean,
    onLockedClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (unlocked) {
        content()
    } else {
        Text(
            text = stringResource(R.string.vip_locked_hint),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .padding(16.dp)
                .clickable(onClick = onLockedClick),
        )
    }
}

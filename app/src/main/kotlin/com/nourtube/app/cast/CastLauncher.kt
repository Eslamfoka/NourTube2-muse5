package com.nourtube.app.cast

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nourtube.app.R
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.extractor.api.StreamResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * A cast button that works from a **video id**, for the screens that only have one.
 *
 * ## Why this exists separately from [CastDeviceSheet]
 *
 * Links & Shared holds a direct media URL on every row, so it can open the device picker straight
 * away. The YouTube player and Live TV do not: they hold an id, and the playable URL is whatever
 * `StreamResolver` produces for it. This resolves that first, then opens the same picker.
 *
 * It also keeps the whole feature out of `:player`. That module cannot see `:app`, where the cast
 * code lives, and the boundary is worth keeping — the player has been the most fragile part of this
 * app, and casting is not a good enough reason to reach into it. So the button is rendered by the
 * **route** in `NourTubeApp`, over the player rather than inside it.
 */
@HiltViewModel
class CastLauncherViewModel @Inject constructor(
    private val streamResolver: StreamResolver,
) : ViewModel() {

    private val _resolvedUrl = MutableStateFlow<String?>(null)
    val resolvedUrl: StateFlow<String?> = _resolvedUrl.asStateFlow()

    private val _isResolving = MutableStateFlow(false)
    val isResolving: StateFlow<Boolean> = _isResolving.asStateFlow()

    /**
     * Resolves [videoId] to a castable URL.
     *
     * The same resolver the local player uses, so an external (`ext_`) link short-circuits to its
     * stored URL and a YouTube id goes through extraction — one path, no per-source special casing.
     */
    fun resolveFor(videoId: String) {
        if (_isResolving.value) return
        _isResolving.value = true
        viewModelScope.launch {
            val result = runCatching { streamResolver.resolveStream(videoId) }.getOrNull()
            _resolvedUrl.value = (result as? AppResult.Success)?.value?.streamUrl
            _isResolving.value = false
        }
    }

    fun clear() {
        _resolvedUrl.value = null
    }
}

/**
 * The cast button for a screen that knows a [videoId] and a [title].
 *
 * Tapping resolves the stream, then opens the device picker. While a cast is running the icon is
 * filled, so the state is visible without opening anything.
 */
@Composable
fun CastVideoButton(
    videoId: String,
    title: String,
    modifier: Modifier = Modifier,
    tint: Color? = null,
) {
    val launcherViewModel: CastLauncherViewModel = hiltViewModel()
    val castViewModel: CastViewModel = hiltViewModel()
    val castState by castViewModel.session.state.collectAsStateWithLifecycle()
    val resolvedUrl by launcherViewModel.resolvedUrl.collectAsStateWithLifecycle()
    var requested by remember { mutableStateOf(false) }

    IconButton(
        onClick = {
            requested = true
            launcherViewModel.resolveFor(videoId)
        },
        modifier = modifier,
    ) {
        Icon(
            imageVector = if (castState.isCasting) Icons.Filled.CastConnected else Icons.Filled.Cast,
            contentDescription = stringResource(
                if (castState.isCasting) R.string.cast_connected else R.string.cast_to_tv,
            ),
            tint = tint ?: if (castState.isCasting) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
    }

    // The picker opens once the URL is known. If resolution fails the sheet still opens, with no
    // devices castable -- better than a button that visibly does nothing at all.
    val url = resolvedUrl
    if (requested && url != null) {
        CastDeviceSheet(
            streamUrl = url,
            title = title,
            onDismiss = {
                requested = false
                launcherViewModel.clear()
            },
        )
    }
}

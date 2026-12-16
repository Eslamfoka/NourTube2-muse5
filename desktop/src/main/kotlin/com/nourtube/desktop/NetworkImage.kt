package com.nourtube.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/**
 * Loads remote images (channel logos, YouTube thumbnails) for the desktop UI. Compose Multiplatform
 * has no built-in async image loader, so this fetches bytes with okhttp and decodes them with the
 * Skia engine that ships inside Compose Desktop — no extra dependency. A small in-memory cache keeps
 * a re-scrolled grid from re-fetching.
 */
private val imageHttp = OkHttpClient()
private val imageCache = ConcurrentHashMap<String, ImageBitmap>()

private suspend fun fetchImage(url: String): ImageBitmap? {
    imageCache[url]?.let { return it }
    return withContext(Dispatchers.IO) {
        runCatching {
            val bytes = imageHttp.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.bytes()
            } ?: return@runCatching null
            val bitmap = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
            imageCache[url] = bitmap
            bitmap
        }.getOrNull()
    }
}

/** An image from [url]; shows a neutral placeholder while loading or if it can't be fetched/decoded. */
@Composable
fun NetworkImage(url: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Fit) {
    var bitmap by remember(url) { mutableStateOf(url?.let { imageCache[it] }) }
    LaunchedEffect(url) {
        if (bitmap == null && !url.isNullOrBlank()) bitmap = fetchImage(url)
    }
    val current = bitmap
    if (current != null) {
        Image(bitmap = current, contentDescription = null, modifier = modifier, contentScale = contentScale)
    } else {
        Box(modifier.background(NourColors.SurfaceVariant))
    }
}

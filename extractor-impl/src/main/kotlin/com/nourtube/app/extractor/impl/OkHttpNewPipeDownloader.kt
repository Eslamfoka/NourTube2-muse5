package com.nourtube.app.extractor.impl

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Response as NewPipeResponse
import okhttp3.Request as OkHttpRequest
import org.schabi.newpipe.extractor.downloader.Request as NewPipeRequest
import java.io.IOException

/**
 * NewPipeExtractor's HTTP abstraction (`org.schabi.newpipe.extractor.downloader.Downloader`,
 * whose only abstract method is `execute(Request): Response`), implemented on top of OkHttp.
 * Registered exactly once via `NewPipe.init(...)` -- see [NewPipeInitializer].
 *
 * [execute] is a synchronous, blocking call by design, mirroring NewPipeExtractor's own
 * synchronous API -- the *callers* ([NewPipeContentSource], [NewPipeStreamResolver]) are
 * responsible for running it off the main thread via `Dispatchers.IO`, not this class.
 */
internal class OkHttpNewPipeDownloader(
    private val client: OkHttpClient = OkHttpClient(),
) : Downloader() {

    override fun execute(request: NewPipeRequest): NewPipeResponse {
        val contentType = request.headers()["Content-Type"]?.firstOrNull()?.toMediaTypeOrNull()

        // OkHttp's Builder.url() throws an unchecked IllegalArgumentException on a malformed URL.
        // That's neither IOException nor ExtractionException, so it would escape the callers'
        // (NewPipeContentSource / NewPipeStreamResolver) catch blocks and crash. Convert it to
        // IOException -- which Downloader.execute() already declares and those callers already
        // catch -- so a bad URL (e.g. from a response shape NewPipeExtractor hasn't caught up to)
        // degrades to an AppResult.Failure instead.
        val okHttpRequestBuilder = try {
            OkHttpRequest.Builder().url(request.url())
        } catch (e: IllegalArgumentException) {
            throw IOException("Malformed request URL: ${request.url()}", e)
        }
        when (request.httpMethod().uppercase()) {
            "GET" -> okHttpRequestBuilder.get()
            "HEAD" -> okHttpRequestBuilder.head()
            else -> okHttpRequestBuilder.method(
                request.httpMethod(),
                (request.dataToSend() ?: ByteArray(0)).toRequestBody(contentType),
            )
        }

        // Request's own contract: "Any default headers should be overridden by these" -- remove
        // any header of the same name OkHttp might set by default before adding the caller's.
        for ((name, values) in request.headers()) {
            okHttpRequestBuilder.removeHeader(name)
            values.forEach { value -> okHttpRequestBuilder.addHeader(name, value) }
        }

        client.newCall(okHttpRequestBuilder.build()).execute().use { response ->
            return NewPipeResponse(
                response.code,
                response.message,
                response.headers.toMultimap(),
                response.body?.string(),
                // The final URL after following any redirects -- YouTube sometimes redirects.
                response.request.url.toString(),
            )
        }
    }
}

package com.nourtube.app.dashboard

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

private val clientJson = Json { ignoreUnknownKeys = true }

/**
 * A minimal Firestore REST client — the only piece of NourTube that talks to a backend.
 *
 * Deliberately plain `HttpURLConnection` on `Dispatchers.IO`, exactly like [VpnServerApi] and the
 * update gate: this app has no other HTTP stack and doesn't need the Firebase SDK (which would drag
 * in the google-services gradle plugin and a chunk of Play-services libraries) just to write a
 * handful of small documents. Authentication is the project API key as a `?key=` query param; the
 * database's *security rules* are what actually gate access (see `docs/firestore.rules`).
 *
 * Every call is best-effort and returns a plain success flag or null — reporting usage must never be
 * able to crash the app or interrupt what the user is doing, so a dead network or a rules rejection
 * degrades silently. Only [FirestoreCodec] (pure) is unit-tested; this network layer is verified on
 * device.
 */
@Singleton
class FirestoreClient @Inject constructor() {

    private fun url(path: String) = "${FirestoreConfig.DOCUMENTS_BASE}/$path?key=${FirestoreConfig.API_KEY}"

    /**
     * Upsert [docId] in [collection] with [fields] (full replace — a PATCH with no update mask
     * writes the whole document). Returns whether it landed.
     */
    suspend fun setDocument(collection: String, docId: String, fields: Map<String, Any?>): Boolean =
        withContext(Dispatchers.IO) {
            send("PATCH", url("$collection/$docId"), FirestoreCodec.encodeDocument(fields)) != null
        }

    /**
     * Every document in [collection] (one page; [pageSize] up to 300 covers a personal-scale user
     * base without paging). Empty on any failure. Used by the dashboard to read all installs and all
     * counters and aggregate them client-side — there is no server doing aggregation.
     */
    suspend fun listCollection(
        collection: String,
        bearerToken: String? = null,
        pageSize: Int = 300,
    ): List<FirestoreDoc> = withContext(Dispatchers.IO) {
        val body = request("GET", url(collection).replace("?key=", "?pageSize=$pageSize&key="), null, bearerToken)
        body?.let { FirestoreCodec.decodeCollection(it) }.orEmpty()
    }

    /**
     * Atomically increment `count` on [collection]/[docId] by one, creating the document (with its
     * display [name]) if it doesn't exist yet.
     *
     * This is how anonymous channel/topic popularity is counted without a server: each device bumps
     * a per-channel counter, and the counter document holds no device identity at all — just the
     * channel name and a number. Uses a single `commit` write combining an upsert of `name` with an
     * `increment` transform on `count`, which Firestore applies atomically and which creates the doc
     * on first touch.
     */
    suspend fun incrementCounter(collection: String, docId: String, name: String): Boolean =
        withContext(Dispatchers.IO) {
            val docPath = "projects/${FirestoreConfig.PROJECT_ID}/databases/(default)/documents/$collection/$docId"
            val commitBody = buildJsonObject {
                put("writes", buildJsonArray {
                    add(buildJsonObject {
                        put("update", buildJsonObject {
                            put("name", docPath)
                            put("fields", buildJsonObject {
                                put("name", buildJsonObject { put("stringValue", name) })
                            })
                        })
                        put("updateMask", buildJsonObject {
                            put("fieldPaths", buildJsonArray { add(JsonPrimitive("name")) })
                        })
                        put("updateTransforms", buildJsonArray {
                            add(buildJsonObject {
                                put("fieldPath", "count")
                                put("increment", buildJsonObject { put("integerValue", "1") })
                            })
                        })
                    })
                })
            }
            val commitUrl =
                "https://firestore.googleapis.com/v1/projects/${FirestoreConfig.PROJECT_ID}/databases/(default)/documents:commit?key=${FirestoreConfig.API_KEY}"
            send("POST", commitUrl, clientJson.encodeToString(JsonObject.serializer(), commitBody)) != null
        }

    // ---- transport ----

    private fun send(method: String, fullUrl: String, body: String): String? = request(method, fullUrl, body, null)

    private fun request(method: String, fullUrl: String, body: String?, bearerToken: String? = null): String? {
        val connection = runCatching { URL(fullUrl).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            connection.requestMethod = method
            connection.connectTimeout = 12_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept", "application/json")
            if (bearerToken != null) connection.setRequestProperty("Authorization", "Bearer $bearerToken")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(body) }
            }
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { connection.disconnect() }
        }
    }
}

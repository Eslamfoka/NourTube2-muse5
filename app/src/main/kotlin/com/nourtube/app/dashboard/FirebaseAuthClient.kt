package com.nourtube.app.dashboard

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

private val authJson = Json { ignoreUnknownKeys = true }

/**
 * Signs the owner's build in to Firebase, to obtain the token that proves "this is the owner" on
 * dashboard reads.
 *
 * Only the `personal` build ever calls this — it's the sole holder of [DashboardAuth.credentials];
 * the Shared build's credentials are null, so [signIn] there returns null and its reports stay
 * anonymous (writes need no auth).
 *
 * Stateless on purpose: it signs in fresh each time a token is needed rather than caching and
 * refreshing one. Dashboard reads happen rarely (opening the screen, a 2-hour poll), so one extra
 * REST call is far simpler than tracking a 1-hour token's expiry and exchanging refresh tokens — and
 * a fresh sign-in can't hand back an expired token.
 */
@Singleton
class FirebaseAuthClient @Inject constructor() {

    /** A fresh Firebase ID token for the owner account, or null if there's no credential or it fails. */
    suspend fun signIn(): String? = withContext(Dispatchers.IO) {
        val creds = DashboardAuth.credentials ?: return@withContext null
        val url = "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=${FirestoreConfig.API_KEY}"
        val body = """{"email":"${creds.email}","password":"${creds.password}","returnSecureToken":true}"""
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull()
            ?: return@withContext null
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 12_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(body) }
            if (connection.responseCode !in 200..299) return@withContext null
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            authJson.parseToJsonElement(response).jsonObject["idToken"]?.jsonPrimitive?.content
        } catch (e: Exception) {
            null
        } finally {
            runCatching { connection.disconnect() }
        }
    }
}

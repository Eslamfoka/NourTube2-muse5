package com.nourtube.app.dashboard

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Firestore project this app reports to. Both build flavours share one project (`nourtube-133be`);
 * the API key is project-wide, and the same in both entries of `google-services.json`.
 *
 * **This key is not a secret and does not need to be.** It's a Firebase API key — it identifies the
 * project, it doesn't authorise anything privileged, and it ships inside every APK regardless. What
 * actually controls who can read or write is the Firestore *security rules* (see
 * `docs/firestore.rules`), not the key. So it lives here as a plain constant.
 */
object FirestoreConfig {
    const val PROJECT_ID = "nourtube-133be"
    const val API_KEY = "AIzaSyAVOHMFCxnIbkSqVz4eFQr7dicLoky_Lq0"

    /** REST base for the project's default database. Append `/{collection}` or `/{collection}/{docId}`. */
    const val DOCUMENTS_BASE =
        "https://firestore.googleapis.com/v1/projects/$PROJECT_ID/databases/(default)/documents"
}

private val firestoreJson = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * Encode/decode for Firestore's REST "typed value" document shape, which is fiddly enough to be
 * worth isolating and unit-testing on its own — every field is wrapped in a one-key object naming
 * its type (`{"stringValue": "x"}`, `{"integerValue": "5"}`), integers are strings, and arrays nest
 * two levels deep. Getting this subtly wrong fails silently at runtime against a live database, so
 * it's pure here and tested without a network.
 *
 * Only the value kinds this feature uses are handled: string, long/int, boolean, and list-of-string.
 * Anything else encodes as a string so a caller mistake degrades to a readable field rather than a
 * dropped one.
 */
object FirestoreCodec {

    /** A `{"fields": {...}}` document body for [fields]. Values may be String, Long/Int, Boolean, List<String>. */
    fun encodeDocument(fields: Map<String, Any?>): String =
        firestoreJson.encodeToString(JsonObject.serializer(), encodeFieldsObject(fields))

    internal fun encodeFieldsObject(fields: Map<String, Any?>): JsonObject = buildJsonObject {
        put("fields", buildJsonObject {
            fields.forEach { (key, value) -> put(key, encodeValue(value)) }
        })
    }

    private fun encodeValue(value: Any?): JsonObject = buildJsonObject {
        when (value) {
            null -> put("nullValue", JsonPrimitive(null as String?))
            is Boolean -> put("booleanValue", JsonPrimitive(value))
            is Int -> put("integerValue", JsonPrimitive(value.toString()))
            is Long -> put("integerValue", JsonPrimitive(value.toString()))
            is List<*> -> put("arrayValue", buildJsonObject {
                put("values", buildJsonArray { value.forEach { add(encodeValue(it?.toString())) } })
            })
            else -> put("stringValue", JsonPrimitive(value.toString()))
        }
    }

    /**
     * The plain field map from a Firestore document JSON (a single doc, or one entry of a list
     * response). Returns an empty map for anything without a readable `fields` object. Pure.
     */
    fun decodeDocument(json: String): Map<String, Any?> =
        runCatching { firestoreJson.parseToJsonElement(json).jsonObject }
            .getOrNull()
            ?.let { decodeFieldsObject(it) }
            .orEmpty()

    internal fun decodeFieldsObject(doc: JsonObject): Map<String, Any?> {
        val fields = doc["fields"]?.jsonObject ?: return emptyMap()
        return fields.mapValues { (_, v) -> decodeValue(v.jsonObject) }
    }

    private fun decodeValue(value: JsonObject): Any? {
        value["stringValue"]?.let { return it.jsonPrimitive.contentOrNull }
        value["integerValue"]?.let { return it.jsonPrimitive.contentOrNull?.toLongOrNull() }
        value["booleanValue"]?.let { return it.jsonPrimitive.booleanOrNull }
        value["doubleValue"]?.let { return it.jsonPrimitive.contentOrNull?.toDoubleOrNull() }
        value["arrayValue"]?.jsonObject?.get("values")?.jsonArray?.let { arr ->
            return arr.mapNotNull { decodeValue(it.jsonObject) }
        }
        return null
    }

    /**
     * The document ids and fields from a Firestore list response (`GET .../{collection}`), whose
     * body is `{"documents": [{"name": ".../{id}", "fields": {...}}, ...]}`. Missing/empty → empty.
     * The `name` is the full resource path; the id is its last segment. Pure.
     */
    fun decodeCollection(json: String): List<FirestoreDoc> {
        val root = runCatching { firestoreJson.parseToJsonElement(json).jsonObject }.getOrNull() ?: return emptyList()
        val docs = root["documents"]?.jsonArray ?: return emptyList()
        return docs.mapNotNull { element ->
            val obj = element.jsonObject
            val path = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            FirestoreDoc(id = path.substringAfterLast('/'), fields = decodeFieldsObject(obj))
        }
    }
}

/** One document from a collection read: its id and decoded fields. */
data class FirestoreDoc(val id: String, val fields: Map<String, Any?>)

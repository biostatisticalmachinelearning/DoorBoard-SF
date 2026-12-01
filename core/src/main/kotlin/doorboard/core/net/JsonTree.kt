package doorboard.core.net

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.time.Instant
import java.time.OffsetDateTime

/** A response body that couldn't be understood. */
class ParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Shared JSON configuration: tolerant of fields we don't know about. */
val DoorJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

/** Parses [body] (BOM stripped) into a tree, turning any failure into a [ParseException]. */
internal fun parseTree(body: String): JsonElement = try {
    DoorJson.parseToJsonElement(Body.stripBom(body).trim())
} catch (e: Exception) {
    throw ParseException("not valid JSON", e)
}

internal fun JsonElement?.obj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject

/** Feeds that return "an object, or an array of them" depending on count. */
internal fun JsonElement?.list(): List<JsonElement> = when (this) {
    null, JsonNull -> emptyList()
    is JsonArray -> this
    else -> listOf(this)
}

internal fun JsonElement?.listAt(key: String): List<JsonElement> = (this as? JsonObject)?.get(key).list()

internal fun JsonElement?.str(key: String): String? {
    val p = (this as? JsonObject)?.get(key) as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.content
}

internal fun JsonElement?.bool(key: String): Boolean {
    val p = (this as? JsonObject)?.get(key) as? JsonPrimitive ?: return false
    return p.booleanOrNull ?: p.content.equals("true", ignoreCase = true)
}

/** ISO-8601 with `Z` or an offset. */
internal fun parseInstant(s: String?): Instant? {
    if (s.isNullOrBlank()) return null
    return runCatching { OffsetDateTime.parse(s).toInstant() }.getOrNull()
        ?: runCatching { Instant.parse(s) }.getOrNull()
}

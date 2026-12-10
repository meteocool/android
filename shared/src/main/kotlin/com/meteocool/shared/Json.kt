package com.meteocool.shared

import com.google.gson.JsonElement
import com.google.gson.JsonObject

/* Lenient reads of the API's JSON: a field of the wrong type is a missing one. */

internal fun JsonElement?.asObjectOrNull(): JsonObject? = this?.takeIf { it.isJsonObject }?.asJsonObject
internal fun JsonObject.obj(key: String): JsonObject? = get(key).asObjectOrNull()
internal fun JsonObject.string(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
internal fun JsonObject.long(key: String): Long? =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong
internal fun JsonObject.double(key: String): Double? =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
internal fun JsonObject.bool(key: String): Boolean? =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean

/** The JSON in [text], or null if it is not JSON. */
internal fun parseJsonOrNull(text: String): JsonElement? = try {
    com.google.gson.JsonParser.parseString(text)
} catch (e: RuntimeException) {
    null
}

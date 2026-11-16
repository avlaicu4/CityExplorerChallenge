package com.example.cityexplorerchallenge.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Converts between kotlinx.serialization JSON (used by the Firebase AI SDK)
 * and org.json (used by the app's tools). Pure Kotlin, unit tested.
 */
object JsonBridge {
    fun toOrgJson(args: Map<String, JsonElement>): JSONObject {
        val result = JSONObject()
        args.forEach { (key, value) -> result.put(key, toOrgValue(value)) }
        return result
    }

    private fun toOrgValue(element: JsonElement): Any = when (element) {
        is JsonNull -> JSONObject.NULL
        is JsonObject -> toOrgJson(element)
        is JsonArray -> JSONArray().also { array -> element.forEach { array.put(toOrgValue(it)) } }
        is JsonPrimitive -> when {
            element.isString -> element.content
            element.booleanOrNull != null -> element.booleanOrNull!!
            element.longOrNull != null -> element.longOrNull!!
            element.doubleOrNull != null -> element.doubleOrNull!!
            else -> element.content
        }
    }

    /** Parses a tool result; null if it is not a JSON object. */
    fun parseObject(text: String): JsonObject? =
        runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
}

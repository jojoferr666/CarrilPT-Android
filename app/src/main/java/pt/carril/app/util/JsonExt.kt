package pt.carril.app.util

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Leitura tolerante de JSON. As APIs públicas usadas (IP e comboios.live) não têm
 * contrato formal; estes helpers aceitam números como texto, nulos e chaves em falta,
 * para que uma pequena mudança no servidor não rebente a app.
 */
@OptIn(ExperimentalSerializationApi::class)
val AppJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
}

fun parseJson(text: String): JsonElement = AppJson.parseToJsonElement(text)

fun JsonElement?.obj(): JsonObject? = this as? JsonObject
fun JsonElement?.arr(): JsonArray? = this as? JsonArray

fun JsonObject.el(key: String): JsonElement? = this[key]?.takeUnless { it is JsonNull }

fun JsonObject.str(key: String): String? {
    val v = el(key) ?: return null
    return when (v) {
        is JsonPrimitive -> v.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
        else -> v.toString()
    }
}

fun JsonObject.long(key: String): Long? {
    val v = el(key) as? JsonPrimitive ?: return null
    return v.longOrNull ?: v.doubleOrNull?.toLong() ?: v.contentOrNull?.trim()?.toLongOrNull()
}

fun JsonObject.int(key: String): Int? = long(key)?.toInt()

fun JsonObject.double(key: String): Double? {
    val v = el(key) as? JsonPrimitive ?: return null
    return v.doubleOrNull ?: v.contentOrNull?.trim()?.replace(',', '.')?.toDoubleOrNull()
}

fun JsonObject.bool(key: String): Boolean? {
    val v = el(key) as? JsonPrimitive ?: return null
    return v.booleanOrNull ?: when (v.contentOrNull?.lowercase()) {
        "1", "true", "sim", "s" -> true
        "0", "false", "nao", "não", "n" -> false
        else -> null
    }
}

fun JsonObject.child(key: String): JsonObject? = el(key).obj() ?: str(key)?.let {
    runCatching { parseJson(it).obj() }.getOrNull()
}

fun JsonObject.list(key: String): JsonArray? = el(key).arr() ?: str(key)?.let {
    runCatching { parseJson(it).arr() }.getOrNull()
}

/** Lista de strings que pode vir como array JSON, array serializado em texto ou "a,b,c". */
fun JsonObject.stringList(key: String): List<String> {
    val v = el(key) ?: return emptyList()
    if (v is JsonArray) return v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.filter { it.isNotEmpty() }
    val raw = (v as? JsonPrimitive)?.contentOrNull ?: return emptyList()
    val asArray = runCatching { parseJson(raw).arr() }.getOrNull()
    if (asArray != null) return asArray.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }.filter { it.isNotEmpty() }
    return raw.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
}

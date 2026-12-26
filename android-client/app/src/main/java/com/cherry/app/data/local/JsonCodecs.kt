package com.cherry.app.data.local

import android.util.LruCache
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Serializable
data class NoteItem(
    val id: String,
    val text: String,
    val created_at: String = "",
)

@Serializable
data class SubtaskItem(
    val subtask_id: String,
    val title: String,
    val is_completed: Boolean = false,
)

object JsonCodecs {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        isLenient = true
    }

    private val intListCache = LruCache<String, List<Int>>(256)
    private val noteItemsCache = LruCache<String, List<NoteItem>>(128)
    private val subtasksCache = LruCache<String, List<SubtaskItem>>(256)

    fun nowUtcIso(): String =
        DateTimeFormatter.ISO_INSTANT.format(Instant.now().atOffset(ZoneOffset.UTC))

    fun decodeIntList(raw: String?): List<Int> {
        if (raw.isNullOrBlank() || raw == "[]") return emptyList()
        intListCache.get(raw)?.let { return it }
        val parsed = runCatching { json.decodeFromString<List<Int>>(raw) }.getOrDefault(emptyList())
        intListCache.put(raw, parsed)
        return parsed
    }

    fun encodeIntList(items: List<Int>): String = json.encodeToString(items.distinct().sorted())

    fun decodeNoteItems(raw: String?): List<NoteItem> {
        if (raw.isNullOrBlank() || raw == "[]") return emptyList()
        noteItemsCache.get(raw)?.let { return it }
        val parsed = runCatching { json.decodeFromString<List<NoteItem>>(raw) }.getOrDefault(emptyList())
        noteItemsCache.put(raw, parsed)
        return parsed
    }

    fun encodeNoteItems(items: List<NoteItem>): String = json.encodeToString(items)

    fun decodeSubtasks(raw: String?): List<SubtaskItem> {
        if (raw.isNullOrBlank() || raw == "[]") return emptyList()
        subtasksCache.get(raw)?.let { return it }
        val parsed = runCatching { json.decodeFromString<List<SubtaskItem>>(raw) }.getOrDefault(emptyList())
        subtasksCache.put(raw, parsed)
        return parsed
    }

    fun encodeSubtasks(items: List<SubtaskItem>): String = json.encodeToString(items)

    fun decodeStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    fun encodeStringList(items: List<String>): String = json.encodeToString(items.distinct())

    fun decodeStatusMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    fun encodeStatusMap(map: Map<String, String>): String = json.encodeToString(map)

    fun parseStatusMapElement(el: JsonElement?): Map<String, String> {
        val obj = el as? JsonObject ?: return emptyMap()
        return obj.entries.mapNotNull { (k, v) ->
            val strVal = runCatching { v.jsonPrimitive.contentOrNull }.getOrNull() ?: return@mapNotNull null
            k to strVal
        }.toMap()
    }

    fun statusMapToJsonObject(map: Map<String, String>): JsonObject = buildJsonObject {
        map.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
    }

    fun parseIntListElement(el: JsonElement?): List<Int> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { it.jsonPrimitive.intOrNull }.distinct().sorted()
    }

    fun parseNoteItemsElement(el: JsonElement?): List<NoteItem> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val text = obj.str("text")?.trim().orEmpty()
            if (text.isEmpty()) return@mapNotNull null
            NoteItem(
                id = obj.str("id").orEmpty(),
                text = text,
                created_at = obj.str("created_at").orEmpty(),
            )
        }
    }

    fun parseSubtasksElement(el: JsonElement?): List<SubtaskItem> {
        val arr = el as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val id = obj.str("subtask_id") ?: return@mapNotNull null
            SubtaskItem(
                subtask_id = id,
                title = obj.str("title").orEmpty(),
                is_completed = obj["is_completed"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false,
            )
        }
    }

    fun JsonObject.str(key: String): String? {
        val el = this[key] ?: return null
        if (el is JsonNull) return null
        return runCatching { el.jsonPrimitive.contentOrNull }.getOrNull()
    }

    fun JsonObject.dbl(key: String): Double? {
        val el = this[key] ?: return null
        if (el is JsonNull) return null
        return runCatching { el.jsonPrimitive.doubleOrNull }.getOrNull()
    }

    fun JsonObject.intVal(key: String): Int? {
        val el = this[key] ?: return null
        if (el is JsonNull) return null
        return runCatching { el.jsonPrimitive.intOrNull }.getOrNull()
    }

    fun JsonObject.boolVal(key: String): Boolean? {
        val el = this[key] ?: return null
        if (el is JsonNull) return null
        return runCatching { el.jsonPrimitive.contentOrNull?.toBooleanStrictOrNull() }.getOrNull()
    }

    fun noteItemsToJsonArray(items: List<NoteItem>): JsonArray = buildJsonArray {
        items.forEach { n ->
            add(
                buildJsonObject {
                    put("id", JsonPrimitive(n.id))
                    put("text", JsonPrimitive(n.text))
                    put("created_at", JsonPrimitive(n.created_at))
                }
            )
        }
    }

    fun subtasksToJsonArray(items: List<SubtaskItem>): JsonArray = buildJsonArray {
        items.forEach { st ->
            add(
                buildJsonObject {
                    put("subtask_id", JsonPrimitive(st.subtask_id))
                    put("title", JsonPrimitive(st.title))
                    put("is_completed", JsonPrimitive(st.is_completed))
                }
            )
        }
    }

    fun intListToJsonArray(items: List<Int>): JsonArray = buildJsonArray {
        items.distinct().sorted().forEach { add(JsonPrimitive(it)) }
    }

    fun parseJsonObject(raw: String): JsonObject =
        runCatching { json.parseToJsonElement(raw).jsonObject }.getOrDefault(JsonObject(emptyMap()))
}

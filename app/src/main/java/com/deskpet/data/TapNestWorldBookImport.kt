package com.deskpet.data

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Read common character-book JSON exports locally. Imported entries are inert
 * until the user enables AI mode and the entry's own mounting rules permit it.
 */
internal object TapNestWorldBookImport {
    fun parse(text: String): List<AiWorldBookEntry> {
        require(text.length <= 1_000_000) { "世界书文件过大" }
        val root = JSONTokener(text).nextValue()
        val entries = when (root) {
            is JSONObject -> root.opt("entries") ?: root.opt("worldBooks") ?: root
            is JSONArray -> root
            else -> error("不支持的世界书结构")
        }
        val books = when (entries) {
            is JSONArray -> (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
            is JSONObject -> if (entries.has("content")) listOf(entries)
                else entries.keys().asSequence().toList()
                    .sortedWith(compareBy<String> { it.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it })
                    .mapNotNull { entries.optJSONObject(it) }
            else -> emptyList()
        }
        return books.take(40).mapNotNull { item ->
            val content = item.optString("content").trim()
            if (content.isBlank()) return@mapNotNull null
            val rawKeys = item.opt("key") ?: item.opt("keys") ?: item.opt("keywords")
            val keys = when (rawKeys) {
                is JSONArray -> (0 until rawKeys.length()).map { rawKeys.optString(it) }
                    .filter { it.isNotBlank() }.joinToString(", ")
                is String -> rawKeys
                else -> ""
            }
            val alwaysOn = item.optBoolean("constant", false) ||
                item.optBoolean("alwaysOn", false)
            val enabled = item.optBoolean("enabled", true) &&
                !item.optBoolean("disable", false) &&
                !item.optBoolean("disabled", false)
            AiWorldBookEntry(
                title = item.optString("comment").ifBlank {
                    item.optString("name").ifBlank { item.optString("title") }
                }.take(80),
                content = content.take(6000),
                enabled = enabled,
                keywords = keys.take(500),
                keywordOnly = keys.isNotBlank() && !alwaysOn
            )
        }
    }
}

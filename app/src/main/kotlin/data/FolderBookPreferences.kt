package io.github.fpqc.doxa.data

import android.content.Context
import io.github.fpqc.doxa.BOOK_REPLACEMENTS_KEY
import io.github.fpqc.doxa.TTS_REPLACEMENTS_KEY
import io.github.fpqc.doxa.epubreader.FORMAT_IS_LOCAL_PREFIX
import io.github.fpqc.doxa.epubreader.SETTINGS_PREFS_NAME
import io.github.fpqc.doxa.epubreader.StyleField
import io.github.fpqc.doxa.epubreader.THEME_IS_LOCAL_PREFIX
import io.github.fpqc.doxa.epubreader.writeStyle
import io.github.fpqc.doxa.replacementPreferencesLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * Both preferences files survive backup. A restored folder can remap a book to a
 * new ID and immediately reuse its old ID for a sibling. As with the PDF sidecars,
 * copy before Room commits, accept identical retries, then retire matching originals.
 */
internal fun copyFolderBookPreferences(context: Context, oldId: String, newId: String, retireSource: Boolean) {
    require(oldId.isNotBlank() && newId.isNotBlank() && oldId != newId)
    val styles = context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
    val rules = context.getSharedPreferences("reader_prefs", Context.MODE_PRIVATE)
    val prefixes = StyleField.entries.map { it.prefix } + listOf(FORMAT_IS_LOCAL_PREFIX, THEME_IS_LOCAL_PREFIX)
    val conflict = "Cannot migrate this book because its destination has different reading preferences."

    // Both replacement stores save a single JSON string shared by all books.
    // Serialize with their writers and preserve unknown fields and exact rule IDs.
    synchronized(replacementPreferencesLock) {
        val snapshot = styles.all
        val changes = mutableMapOf<String, Any?>()
        for (prefix in prefixes) {
            val source = snapshot[prefix + oldId]
            val target = snapshot[prefix + newId]
            if (retireSource) {
                if (source != null && source == target) changes[prefix + oldId] = null
            } else {
                check(target == null || target == source) { conflict }
                if (source != null && target == null) changes[prefix + newId] = source
            }
        }

        val updates = rules.edit()
        var changed = false
        for (key in listOf(BOOK_REPLACEMENTS_KEY, TTS_REPLACEMENTS_KEY)) {
            val raw = rules.getString(key, null)?.takeIf(String::isNotBlank) ?: continue
            val before = Json.parseToJsonElement(raw).jsonObject
            val after = before.toMutableMap()
            val fields = if (key == BOOK_REPLACEMENTS_KEY) listOf("fileRules") else listOf("bookRules", "bookSettings")
            for (field in fields) {
                val entries = before[field]?.jsonObject ?: continue
                val source = entries[oldId]
                val target = entries[newId]
                if (retireSource) {
                    if (source != null && source == target) after[field] = JsonObject(entries - oldId)
                } else {
                    check(target == null || target == source) { conflict }
                    if (source != null && target == null) after[field] = JsonObject(entries + (newId to source))
                }
            }
            if (key == BOOK_REPLACEMENTS_KEY) {
                val disabled = before["disabledLocalBooks"]?.jsonArray.orEmpty()
                val source = JsonPrimitive(oldId)
                val target = JsonPrimitive(newId)
                if (retireSource) {
                    if (target in disabled) after["disabledLocalBooks"] = JsonArray(disabled - source)
                } else {
                    check(target !in disabled || source in disabled) { conflict }
                    if (source in disabled && target !in disabled) after["disabledLocalBooks"] = JsonArray(disabled + target)
                }
            }
            if (after != before) {
                updates.putString(key, JsonObject(after).toString())
                changed = true
            }
        }

        // Validate both files before the first write. On partial failure the old
        // keys survive, and a retry accepts any already copied fields.
        styles.writeStyle(changes, persistBeforeMigration = true)
        if (changed) check(updates.commit()) { "Could not save book replacements. Retry the folder scan." }
    }
}

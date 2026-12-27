package io.github.fpqc.doxa.opds

import android.content.SharedPreferences
import io.github.fpqc.doxa.shared.opds.SharedOpdsCatalogs
import java.util.UUID
import kotlinx.serialization.json.*

internal class CatalogStorageFailure : Exception()

/** One authenticated value covers credentials and token-bearing URLs together. */
internal class OpdsCatalogStore(private val prefs: SharedPreferences, private val cipher: OpdsCryptor) {
    private companion object {
        const val KEY = "opds_catalogs_json"
        const val AAD = "doxa.opds.catalog.v1"
        const val PREFIX = "sealed:"
        val lock = Any()
        val fields = setOf("id", "title", "url", "username", "password", "isDefault")
    }

    private inline fun <T> locked(block: () -> T): T = synchronized(lock) {
        try {
            block()
        } catch (_: Exception) {
            // Parser and provider exception messages may contain private input.
            throw CatalogStorageFailure()
        }
    }

    fun migrateIfPresent() = locked {
        val raw = prefs.getString(KEY, null) ?: return@locked
        if (!raw.startsWith(PREFIX)) read(raw)
        Unit
    }

    fun load(): List<OpdsCatalog> = locked {
        val raw = prefs.getString(KEY, null)
        if (raw != null) read(raw) else {
            val defaults = SharedOpdsCatalogs.defaultCatalogs { UUID.randomUUID().toString() }
            write(SharedOpdsCatalogs.encode(defaults), null)
            defaults
        }
    }

    fun update(change: (List<OpdsCatalog>) -> List<OpdsCatalog>): List<OpdsCatalog> = locked {
        val before = load()
        val after = change(before)
        if (after != before) {
            val json = SharedOpdsCatalogs.encode(after)
            check(decode(json) == after)
            write(json, prefs.getString(KEY, null))
        }
        after
    }

    private fun read(raw: String): List<OpdsCatalog> {
        if (raw.startsWith(PREFIX)) return decode(cipher.open(raw.removePrefix(PREFIX), AAD))
        val catalogs = decode(raw)
        write(raw, raw)
        return catalogs
    }

    // The shared decoder tolerates partial lists. Never save a partial recovery over the original.
    private fun decode(json: String): List<OpdsCatalog> {
        val rows = Json.parseToJsonElement(json).jsonArray
        for (row in rows) {
            val obj = row.jsonObject
            require(fields.containsAll(obj.keys))
            for (field in listOf("id", "title", "url")) {
                val value = obj.getValue(field).jsonPrimitive
                require(value.isString && value.content.isNotBlank())
            }
            for (field in listOf("username", "password")) {
                obj[field]?.let { require(it is JsonNull || it.jsonPrimitive.isString) }
            }
            obj["isDefault"]?.jsonPrimitive?.let { require(!it.isString && it.booleanOrNull != null) }
        }
        val catalogs = SharedOpdsCatalogs.decode(json)
        require(catalogs.size == rows.size && catalogs.map { it.id }.toSet().size == rows.size)
        return catalogs
    }

    private fun write(json: String, previous: String?) {
        val sealed = cipher.seal(json, AAD)
        check(cipher.open(sealed, AAD) == json)
        // commit changes the in-memory map even when disk persistence fails.
        if (!prefs.edit().putString(KEY, PREFIX + sealed).commit()) {
            prefs.edit().putString(KEY, previous).commit()
            throw CatalogStorageFailure()
        }
    }
}

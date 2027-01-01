package io.github.fpqc.doxa

import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.fpqc.doxa.shared.cloudFolderRootId
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

internal object SyncedFolderPrefs {
    const val KEY_SYNCED_FOLDERS_JSON = "synced_folders_list_json"
    const val KEY_LEGACY_SYNCED_FOLDER_URI = "synced_folder_uri"
    const val KEY_LEGACY_LAST_FOLDER_SCAN_TIME = "last_folder_scan_time"

    // All writers run in the app process. Never hold the preference monitor over
    // a provider lookup, scan, permission change or database operation.
    fun loadAndMigrate(
        prefs: SharedPreferences,
        resolveName: (String) -> String,
    ): List<SyncedFolder> {
        while (true) {
            val json = prefs.getString(KEY_SYNCED_FOLDERS_JSON, null)
            val legacy = prefs.getString(KEY_LEGACY_SYNCED_FOLDER_URI, null)
            val decoded = decodeSyncedFolders(
                json, legacy, prefs.getLong(KEY_LEGACY_LAST_FOLDER_SCAN_TIME, 0L), resolveName,
            )
            val folders = decoded.map { folder ->
                val root = folder.cloudRootId?.trim()?.takeIf { it.isNotEmpty() }
                if (root != null && root == folder.cloudRootId) folder
                else folder.copy(cloudRootId = root ?: cloudFolderRootId("android-root:${UUID.randomUUID()}"))
            }
            synchronized(this) {
                if (json == prefs.getString(KEY_SYNCED_FOLDERS_JSON, null) &&
                    legacy == prefs.getString(KEY_LEGACY_SYNCED_FOLDER_URI, null)
                ) {
                    val migrateLegacy = json == null && legacy != null
                    if (migrateLegacy || folders != decoded) {
                        prefs.edit {
                            putString(KEY_SYNCED_FOLDERS_JSON, encodeLocal(folders))
                            if (migrateLegacy) {
                                remove(KEY_LEGACY_SYNCED_FOLDER_URI)
                                remove(KEY_LEGACY_LAST_FOLDER_SCAN_TIME)
                            }
                        }
                    }
                    return folders.distinctBy { it.uriString }
                }
            }
        }
    }

    // The worker may have advanced a watermark since the last UI emission.
    // Apply only the requested edit to the latest bindings, using cached labels
    // for legacy rows. App-private materializations use a separate registry.
    @Synchronized
    fun update(
        prefs: SharedPreferences,
        displayed: List<SyncedFolder>,
        change: (List<SyncedFolder>) -> List<SyncedFolder>,
    ): List<SyncedFolder> {
        val current = decodeSyncedFolders(
            jsonString = prefs.getString(KEY_SYNCED_FOLDERS_JSON, null),
            legacyUri = null,
            legacyNameResolver = { uri -> displayed.firstOrNull { it.uriString == uri }?.name ?: uri },
        ).distinctBy { it.uriString }
        val next = change(current)
        if (next != current) prefs.edit { putString(KEY_SYNCED_FOLDERS_JSON, encodeLocal(next)) }
        return next
    }

    private fun encodeLocal(folders: List<SyncedFolder>): String =
        encodeSyncedFolders(folders.filterNot { it.isAppManaged || it.isCloudPlaceholder })

    @Synchronized
    fun clear(prefs: SharedPreferences) {
        prefs.edit {
            remove(KEY_SYNCED_FOLDERS_JSON)
            remove(KEY_LEGACY_SYNCED_FOLDER_URI)
        }
    }

    /** A completed scan can update only its own still-linked, unchanged binding. */
    @Synchronized
    fun recordScans(prefs: SharedPreferences, completed: List<SyncedFolder>, now: Long) {
        if (completed.isEmpty()) return
        val json = prefs.getString(KEY_SYNCED_FOLDERS_JSON, null) ?: return
        val rows = JSONArray(json)
        var changed = false
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            if (!row.optBoolean("localSyncEnabled", true) || row.optLong("lastScanTime", 0L) >= now) continue
            val uri = row.optString("uri")
            val root = row.optString("cloudRootId").takeIf { it.isNotBlank() }
            val types = decodeAllowedFileTypes(row, ANDROID_SYNCABLE_FILE_TYPES)
            val scanned = completed.any {
                it.localSyncEnabled && it.uriString == uri && it.cloudRootId == root && it.allowedFileTypes == types
            }
            if (scanned) {
                row.put("lastScanTime", now)
                changed = true
            }
        }
        if (changed) prefs.edit { putString(KEY_SYNCED_FOLDERS_JSON, rows.toString()) }
    }

    fun decodeSyncedFolders(
        jsonString: String?,
        legacyUri: String?,
        legacyLastScanTime: Long = 0L,
        legacyNameResolver: (String) -> String = { it },
        syncableTypes: Set<FileType> = ANDROID_SYNCABLE_FILE_TYPES
    ): List<SyncedFolder> {
        if (jsonString == null) {
            return legacyUri
                ?.takeIf { it.isNotBlank() }
                ?.let { uri ->
                    listOf(
                        SyncedFolder(
                            uriString = uri,
                            name = legacyNameResolver(uri),
                            lastScanTime = legacyLastScanTime,
                            allowedFileTypes = syncableTypes,
                            localSyncEnabled = true
                        )
                    )
                }
                .orEmpty()
        }

        return try {
            val array = JSONArray(jsonString)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val uri = obj.optString("uri").takeIf { it.isNotBlank() }
                    if (uri == null) continue
                    val name = obj.optString("name").takeIf { it.isNotBlank() } ?: legacyNameResolver(uri)
                    val cloudRootId = obj.optString("cloudRootId").takeIf { it.isNotBlank() }
                    add(
                        SyncedFolder(
                            uriString = uri,
                            name = name,
                            lastScanTime = obj.optLong("lastScanTime", 0L),
                            allowedFileTypes = decodeAllowedFileTypes(obj, syncableTypes),
                            localSyncEnabled = obj.optBoolean("localSyncEnabled", true),
                            cloudRootId = cloudRootId,
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to parse synced folders JSON")
            emptyList()
        }
    }

    fun encodeSyncedFolders(
        folders: List<SyncedFolder>,
        syncableTypes: Set<FileType> = ANDROID_SYNCABLE_FILE_TYPES
    ): String {
        val jsonArray = JSONArray()
        folders.forEach { folder ->
            val obj = JSONObject()
            obj.put("uri", folder.uriString)
            obj.put("name", folder.name)
            obj.put("lastScanTime", folder.lastScanTime)
            obj.put("localSyncEnabled", folder.localSyncEnabled)
            folder.cloudRootId?.trim()?.takeIf { it.isNotBlank() }?.let { obj.put("cloudRootId", it) }
            val typesArray = JSONArray()
            folder.allowedFileTypes
                .filter { it in syncableTypes }
                .forEach { typesArray.put(it.name) }
            obj.put("allowedFileTypes", typesArray)
            jsonArray.put(obj)
        }
        return jsonArray.toString()
    }

    fun isLocalSyncEnabled(
        jsonString: String?,
        legacyUri: String?,
        folderUriString: String,
        syncableTypes: Set<FileType> = ANDROID_SYNCABLE_FILE_TYPES
    ): Boolean {
        return decodeSyncedFolders(
            jsonString = jsonString,
            legacyUri = legacyUri,
            syncableTypes = syncableTypes
        ).firstOrNull { it.uriString == folderUriString }?.localSyncEnabled == true
    }

    private fun decodeAllowedFileTypes(
        obj: JSONObject,
        syncableTypes: Set<FileType>
    ): Set<FileType> {
        if (!obj.has("allowedFileTypes")) return syncableTypes
        val typesArray = obj.optJSONArray("allowedFileTypes") ?: return syncableTypes
        return buildSet {
            for (i in 0 until typesArray.length()) {
                val type = runCatching { FileType.valueOf(typesArray.getString(i)) }.getOrNull()
                if (type != null && type in syncableTypes) add(type)
            }
        }
    }
}

package io.github.fpqc.doxa

import io.github.fpqc.doxa.epubreader.TestSharedPreferences
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncedFolderPrefsTest {
    @Test
    fun `missing local sync flag defaults enabled`() {
        val folders = SyncedFolderPrefs.decodeSyncedFolders(
            jsonString = """
                [
                  {
                    "uri": "content://folder",
                    "name": "Books",
                    "lastScanTime": 12,
                    "allowedFileTypes": ["PDF"]
                  }
                ]
            """.trimIndent(),
            legacyUri = null,
            syncableTypes = setOf(FileType.PDF, FileType.EPUB)
        )

        assertTrue(folders.single().localSyncEnabled)
        assertTrue(
            SyncedFolderPrefs.isLocalSyncEnabled(
                jsonString = SyncedFolderPrefs.encodeSyncedFolders(
                    folders,
                    syncableTypes = setOf(FileType.PDF, FileType.EPUB)
                ),
                legacyUri = null,
                folderUriString = "content://folder",
                syncableTypes = setOf(FileType.PDF, FileType.EPUB)
            )
        )
    }

    @Test
    fun `disabled local sync flag persists and is checked`() {
        val encoded = SyncedFolderPrefs.encodeSyncedFolders(
            listOf(
                SyncedFolder(
                    uriString = "content://folder",
                    name = "Books",
                    lastScanTime = 12L,
                    allowedFileTypes = setOf(FileType.PDF),
                    localSyncEnabled = false
                )
            ),
            syncableTypes = setOf(FileType.PDF, FileType.EPUB)
        )
        val decoded = SyncedFolderPrefs.decodeSyncedFolders(
            jsonString = encoded,
            legacyUri = null,
            syncableTypes = setOf(FileType.PDF, FileType.EPUB)
        )

        assertFalse(decoded.single().localSyncEnabled)
        assertFalse(
            SyncedFolderPrefs.isLocalSyncEnabled(
                jsonString = encoded,
                legacyUri = null,
                folderUriString = "content://folder",
                syncableTypes = setOf(FileType.PDF, FileType.EPUB)
            )
        )
    }

    private val folder = SyncedFolder("content://books", "Books", 10L, setOf(FileType.PDF), cloudRootId = "root")

    private fun stored(vararg rows: SyncedFolder) = TestSharedPreferences(
        SyncedFolderPrefs.KEY_SYNCED_FOLDERS_JSON to SyncedFolderPrefs.encodeSyncedFolders(rows.toList()),
    )

    private fun TestSharedPreferences.read() =
        SyncedFolderPrefs.loadAndMigrate(this) { error("No provider lookup expected") }

    @Test
    fun legacyMigrationResolvesOnceAndKeepsItsNewRoot() {
        val prefs = TestSharedPreferences(
            SyncedFolderPrefs.KEY_LEGACY_SYNCED_FOLDER_URI to folder.uriString,
            SyncedFolderPrefs.KEY_LEGACY_LAST_FOLDER_SCAN_TIME to 42L,
        )
        val row = SyncedFolderPrefs.loadAndMigrate(prefs) { "Resolved" }.single()
        assertEquals("Resolved", row.name)
        assertEquals(42L, row.lastScanTime)
        assertFalse(row.cloudRootId.isNullOrBlank())
        assertFalse(prefs.contains(SyncedFolderPrefs.KEY_LEGACY_SYNCED_FOLDER_URI))
        assertFalse(prefs.contains(SyncedFolderPrefs.KEY_LEGACY_LAST_FOLDER_SCAN_TIME))
        assertEquals(row, prefs.read().single())
    }

    @Test
    fun migrationCannotRestoreALinkRemovedWhileResolvingItsName() {
        val prefs = TestSharedPreferences(SyncedFolderPrefs.KEY_LEGACY_SYNCED_FOLDER_URI to folder.uriString)
        val result = SyncedFolderPrefs.loadAndMigrate(prefs) {
            SyncedFolderPrefs.clear(prefs)
            "Resolved"
        }
        assertTrue(result.isEmpty())
        assertFalse(prefs.contains(SyncedFolderPrefs.KEY_SYNCED_FOLDERS_JSON))
    }

    @Test
    fun completingAnOldScanCannotRestoreOrAdvanceAChangedBinding() {
        val scan = listOf(folder)
        val unrelated = folder.copy(uriString = "content://other", cloudRootId = "other")
        for (current in listOf(
            unrelated, folder.copy(cloudRootId = "replacement"),
            folder.copy(allowedFileTypes = setOf(FileType.EPUB)), folder.copy(localSyncEnabled = false),
            folder.copy(lastScanTime = 100L),
        )) {
            val prefs = stored(current)
            val before = prefs.getString(SyncedFolderPrefs.KEY_SYNCED_FOLDERS_JSON, null)
            SyncedFolderPrefs.recordScans(prefs, scan, 80L)
            assertEquals(before, prefs.getString(SyncedFolderPrefs.KEY_SYNCED_FOLDERS_JSON, null))
        }
        val prefs = stored(folder)
        SyncedFolderPrefs.clear(prefs)
        SyncedFolderPrefs.recordScans(prefs, scan, 80L)
        assertFalse(prefs.contains(SyncedFolderPrefs.KEY_SYNCED_FOLDERS_JSON))
    }

    @Test
    fun scanKeepsNewRowsNamesAndUnrecognizedProperties() {
        val key = SyncedFolderPrefs.KEY_SYNCED_FOLDERS_JSON
        val second = folder.copy(uriString = "content://second", cloudRootId = "other")
        val prefs = stored(folder.copy(name = "New name"), second)
        val raw = JSONArray(requireNotNull(prefs.getString(key, null)))
        raw.getJSONObject(0).put("extra", 7)
        prefs.edit().putString(key, raw.toString()).apply()
        SyncedFolderPrefs.recordScans(prefs, listOf(folder), 50L)
        assertEquals(listOf(folder.copy(name = "New name", lastScanTime = 50L), second), prefs.read())
        assertEquals(7, JSONArray(requireNotNull(prefs.getString(key, null))).getJSONObject(0).getInt("extra"))
    }

    @Test
    fun aStaleUiEditKeepsCompletedScanAndOtherEdits() {
        val prefs = stored(folder)
        val shown = prefs.read()
        SyncedFolderPrefs.recordScans(prefs, shown, 20L)
        val second = folder.copy(uriString = "content://second", cloudRootId = "other")
        SyncedFolderPrefs.update(prefs, shown) { it + second }
        val rows = SyncedFolderPrefs.update(prefs, shown) {
            it.map { row -> if (row.uriString == folder.uriString) row.copy(localSyncEnabled = false) else row }
        }
        assertEquals(listOf(folder.copy(lastScanTime = 20L, localSyncEnabled = false), second), rows)
        assertEquals(rows, prefs.read())
    }
}

package io.github.fpqc.doxa.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class CloudFolderMigrationTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val accountA = "cloud-folder-account-a"

    @Test
    fun `29 to 30 migration quarantines legacy rows and deduplicates local bindings`() = runTest {
        val databaseName = "v29.db"
        context.deleteDatabase(databaseName)
        val current = Room.databaseBuilder(context, AppDatabase::class.java, databaseName)
            .allowMainThreadQueries()
            .build()
        // Room opens lazily; force creation of the current schema before the
        // SQLite helper performs the intentional 31 -> 29 downgrade below.
        current.openHelper.writableDatabase
        current.close()

        val legacyHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration(
                context = context,
                name = databaseName,
                callback = LegacyCloudFolderCallback(),
            )
        )
        legacyHelper.writableDatabase
        legacyHelper.close()

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, databaseName)
            .addMigrations(
                AppDatabase.MIGRATION_29_30,
                AppDatabase.MIGRATION_30_31,
                AppDatabase.MIGRATION_31_32,
                AppDatabase.MIGRATION_32_33,
                AppDatabase.MIGRATION_33_34,
                AppDatabase.MIGRATION_34_35,
                AppDatabase.MIGRATION_35_36,
                AppDatabase.MIGRATION_36_37,
                AppDatabase.MIGRATION_37_38,
                AppDatabase.MIGRATION_38_39,
                AppDatabase.MIGRATION_39_40,
                AppDatabase.MIGRATION_40_41,
                AppDatabase.MIGRATION_41_42,
                AppDatabase.MIGRATION_42_43,
            )
            .allowMainThreadQueries()
            .build()
        try {
            val dao = migrated.cloudFolderSyncDao()
            assertNotNull(dao.getRoot("", "legacy-root"))
            assertNull(dao.getRoot(accountA, "legacy-root"))
            assertEquals(1, dao.getNodes("", "legacy-root").size)
            assertEquals(1, dao.getTombstones("", "legacy-root").size)
            assertEquals(1, dao.getOutbox("", "legacy-root").size)
            assertEquals(1, dao.getBindingsForDevice("", "legacy-device").size)

            // The newest migration creates the durable progress projection;
            // inserting a row here also verifies all of its columns exist.
            dao.upsertProgress(
                CloudFolderSyncProgressEntity(
                    accountId = "",
                    rootId = "legacy-root",
                    phase = "SCANNING",
                    completedFiles = 0,
                    totalFiles = 2,
                    completedBytes = 0L,
                    totalBytes = 20L,
                    updatedAt = 2L,
                    errorStatus = null,
                )
            )
            assertEquals(2, dao.getProgress("", "legacy-root")?.totalFiles)
            assertTrue(dao.getProgress(accountA, "legacy-root") == null)

            // Provider URIs are intentionally absent from the backup-eligible
            // database after 31 -> 32; recovery requires an explicit rebind in
            // the separate no-backup private database.
            assertNull(dao.getBindingsForDevice("", "legacy-device").single().localUri)
        } finally {
            migrated.close()
            context.deleteDatabase(databaseName)
        }
    }

}

private class LegacyCloudFolderCallback : SupportSQLiteOpenHelper.Callback(29) {
    override fun onCreate(db: SupportSQLiteDatabase) = error("legacy database must already exist")

    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
        error("legacy database must be downgraded from the current schema")

    override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
        listOf(
            "cloud_folder_roots",
            "cloud_folder_bindings",
            "cloud_folder_nodes",
            "cloud_folder_tombstones",
            "cloud_folder_outbox",
            "cloud_folder_conflicts",
            "cloud_folder_pending_materializations",
            "cloud_folder_sync_progress",
            "cloud_book_delete_intents",
        ).forEach { table -> db.execSQL("DROP TABLE IF EXISTS `$table`") }
        db.execSQL(
            """
            CREATE TABLE `cloud_folder_roots` (
                `rootId` TEXT NOT NULL PRIMARY KEY,
                `name` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `createdByDeviceId` TEXT NOT NULL,
                `updatedAt` INTEGER NOT NULL,
                `manifestRevision` INTEGER NOT NULL,
                `fileCount` INTEGER NOT NULL,
                `directoryCount` INTEGER NOT NULL,
                `totalBytes` INTEGER NOT NULL,
                `scannedAt` INTEGER NOT NULL,
                `scanComplete` INTEGER NOT NULL,
                `isDeleted` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE `cloud_folder_bindings` (
                `rootId` TEXT NOT NULL,
                `deviceId` TEXT NOT NULL,
                `localUri` TEXT,
                `permissionState` TEXT NOT NULL,
                `materializationMode` TEXT NOT NULL,
                `lastAcknowledgedRevision` INTEGER NOT NULL,
                `lastScanAt` INTEGER NOT NULL,
                `lastError` TEXT,
                PRIMARY KEY(`rootId`, `deviceId`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE `cloud_folder_nodes` (
                `rootId` TEXT NOT NULL,
                `nodeId` TEXT NOT NULL,
                `relativePath` TEXT NOT NULL,
                `kind` TEXT NOT NULL,
                `contentHash` TEXT,
                `sizeBytes` INTEGER NOT NULL,
                `mimeType` TEXT,
                `fileModifiedAt` INTEGER NOT NULL,
                `revision` INTEGER NOT NULL,
                `modifiedAt` INTEGER NOT NULL,
                `modifiedByDeviceId` TEXT NOT NULL,
                `contentObjectId` TEXT,
                PRIMARY KEY(`rootId`, `nodeId`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE `cloud_folder_tombstones` (
                `rootId` TEXT NOT NULL,
                `nodeId` TEXT NOT NULL,
                `relativePath` TEXT NOT NULL,
                `kind` TEXT NOT NULL,
                `deletedAt` INTEGER NOT NULL,
                `deletedRevision` INTEGER NOT NULL,
                `deletedByDeviceId` TEXT NOT NULL,
                `lastKnownContentHash` TEXT,
                `lastKnownSizeBytes` INTEGER NOT NULL,
                PRIMARY KEY(`rootId`, `nodeId`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE `cloud_folder_outbox` (
                `operationId` TEXT NOT NULL PRIMARY KEY,
                `rootId` TEXT NOT NULL,
                `nodeId` TEXT NOT NULL,
                `operationKind` TEXT NOT NULL,
                `direction` TEXT NOT NULL,
                `relativePath` TEXT NOT NULL,
                `previousRelativePath` TEXT,
                `contentHash` TEXT,
                `sizeBytes` INTEGER NOT NULL,
                `revision` INTEGER NOT NULL,
                `state` TEXT NOT NULL,
                `attempts` INTEGER NOT NULL,
                `nextAttemptAt` INTEGER NOT NULL,
                `lastAttemptAt` INTEGER NOT NULL,
                `lastError` TEXT
            )
            """.trimIndent()
        )

        db.execSQL("INSERT INTO cloud_folder_roots VALUES ('legacy-root', 'Legacy', 1, 'legacy-device', 1, 1, 1, 0, 10, 1, 1, 0)")
        db.execSQL("INSERT INTO cloud_folder_bindings VALUES ('legacy-root', 'legacy-device', 'content://tree/legacy', 'UNKNOWN', 'CLOUD_ONLY', 0, 0, NULL)")
        db.execSQL("INSERT INTO cloud_folder_bindings VALUES ('another-root', 'legacy-device', 'content://tree/legacy', 'UNKNOWN', 'CLOUD_ONLY', 0, 0, NULL)")
        db.execSQL("INSERT INTO cloud_folder_nodes VALUES ('legacy-root', 'legacy-node', 'Book.epub', 'FILE', NULL, 10, 'application/epub+zip', 1, 1, 1, 'legacy-device', NULL)")
        db.execSQL("INSERT INTO cloud_folder_tombstones VALUES ('legacy-root', 'deleted-node', 'Old.epub', 'FILE', 1, 1, 'legacy-device', NULL, 5)")
        db.execSQL("INSERT INTO cloud_folder_outbox VALUES ('legacy-operation', 'legacy-root', 'legacy-node', 'UPLOAD_FILE', 'LOCAL_TO_CLOUD', 'Book.epub', NULL, NULL, 10, 1, 'PENDING', 0, 0, 0, NULL)")
    }
}

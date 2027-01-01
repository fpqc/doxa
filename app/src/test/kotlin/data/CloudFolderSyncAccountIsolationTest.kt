package io.github.fpqc.doxa.data

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import io.github.fpqc.doxa.CloudFolderSyncPrefs
import io.github.fpqc.doxa.shared.CloudFolderDeviceBinding
import io.github.fpqc.doxa.shared.CloudFolderConflictResolution
import io.github.fpqc.doxa.shared.CloudFolderManifest
import io.github.fpqc.doxa.shared.CloudFolderMaterializationMode
import io.github.fpqc.doxa.shared.CloudFolderNode
import io.github.fpqc.doxa.shared.CloudFolderNodeKind
import io.github.fpqc.doxa.shared.CloudFolderPermissionState
import io.github.fpqc.doxa.shared.CloudFolderRoot
import io.github.fpqc.doxa.shared.CloudFolderSyncDirection
import io.github.fpqc.doxa.shared.CloudFolderSyncOperation
import io.github.fpqc.doxa.shared.CloudFolderSyncOperationKind
import io.github.fpqc.doxa.shared.CloudFolderSyncPhase
import io.github.fpqc.doxa.shared.CloudFolderSyncProgress
import io.github.fpqc.doxa.shared.CloudFolderSyncSelection
import io.github.fpqc.doxa.shared.CloudFolderSyncSelectionMode
import io.github.fpqc.doxa.shared.cloudFolderRootId
import io.github.fpqc.doxa.shared.planCloudFolderSync
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class CloudFolderSyncAccountIsolationTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val privateDatabase = Room.inMemoryDatabaseBuilder(context, CloudFolderPrivateDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    private val accountA = "cloud-folder-account-a"
    private val accountB = "cloud-folder-account-b"

    @Before
    fun setUp() {
        CloudFolderSyncPrefs.clear(context, accountA)
        CloudFolderSyncPrefs.clear(context, accountB)
    }

    @After
    fun tearDown() {
        privateDatabase.close()
        CloudFolderSyncPrefs.clear(context, accountA)
        CloudFolderSyncPrefs.clear(context, accountB)
    }

    @Test
    fun `repository state and selection are isolated by account`() = runTest {
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val root = manifest("shared-root")
            val repositoryA = CloudFolderSyncRepository(
                context = context,
                accountId = accountA,
                database = database,
                privateDatabase = privateDatabase,
                deviceId = "shared-device",
            )
            val repositoryB = CloudFolderSyncRepository(
                context = context,
                accountId = accountB,
                database = database,
                privateDatabase = privateDatabase,
                deviceId = "shared-device",
            )
            val binding = CloudFolderDeviceBinding(
                rootId = root.rootId,
                deviceId = "shared-device",
                localUri = "content://tree/shared",
                permissionState = CloudFolderPermissionState.GRANTED,
                materializationMode = CloudFolderMaterializationMode.LOCAL_MIRROR,
            )
            val operation = CloudFolderSyncOperation(
                nodeId = "book",
                kind = CloudFolderSyncOperationKind.UPLOAD_FILE,
                direction = CloudFolderSyncDirection.LOCAL_TO_CLOUD,
                relativePath = "Book.epub",
                revision = 1L,
            )

            repositoryA.saveManifest(root)
            repositoryB.saveManifest(root)
            repositoryA.savePendingMaterialization(root.copy(revision = 2L), now = 42L)
            repositoryA.saveBinding(binding)
            repositoryB.saveBinding(binding)
            val operationIdA = repositoryA.enqueue(root.rootId, operation)
            val operationIdB = repositoryB.enqueue(root.rootId, operation)
            repositoryA.saveProgress(
                CloudFolderSyncProgress(
                    rootId = root.rootId,
                    phase = CloudFolderSyncPhase.UPLOADING,
                    completedFiles = 2,
                    totalFiles = 4,
                    completedBytes = 20L,
                    totalBytes = 40L,
                    updatedAt = 10L,
                )
            )
            repositoryB.saveProgress(
                CloudFolderSyncProgress(
                    rootId = root.rootId,
                    phase = CloudFolderSyncPhase.FAILED,
                    errorStatus = "network",
                    updatedAt = 11L,
                )
            )
            repositoryA.setSelection(
                CloudFolderSyncSelection(
                    mode = CloudFolderSyncSelectionMode.SELECTED,
                    selectedRootIds = setOf(root.rootId),
                )
            )

            assertNotNull(repositoryA.getManifest(root.rootId))
            assertNotNull(repositoryB.getManifest(root.rootId))
            assertEquals(2L, repositoryA.getPendingMaterialization(root.rootId)?.revision)
            assertNull(repositoryB.getPendingMaterialization(root.rootId))
            assertNotNull(repositoryA.getBinding(root.rootId))
            assertNotNull(repositoryB.findBindingForLocalUri(binding.localUri!!, "shared-device"))
            assertEquals(1, repositoryA.getOutbox(root.rootId).size)
            assertEquals(1, repositoryB.getOutbox(root.rootId).size)
            assertNotNull(repositoryA.getOutbox(root.rootId).single { it.operationId == operationIdA })
            assertNotNull(repositoryB.getOutbox(root.rootId).single { it.operationId == operationIdB })
            assertEquals(2, repositoryA.getProgress(root.rootId)?.completedFiles)
            assertEquals(CloudFolderSyncPhase.FAILED, repositoryB.getProgress(root.rootId)?.phase)
            assertTrue(repositoryA.selection().includes(root.rootId))
            assertFalse(repositoryB.selection().includes(root.rootId))
            assertNotEquals(operationIdA, operationIdB)

            repositoryA.clearAccountState()

            assertNull(repositoryA.getManifest(root.rootId))
            assertNull(repositoryA.getPendingMaterialization(root.rootId))
            assertNull(repositoryA.getBinding(root.rootId))
            assertTrue(repositoryA.getOutbox(root.rootId).isEmpty())
            assertNull(repositoryA.getProgress(root.rootId))
            assertEquals(CloudFolderSyncSelection.Default, repositoryA.selection())
            assertNotNull(repositoryB.getManifest(root.rootId))
            assertNull(repositoryB.getPendingMaterialization(root.rootId))
            assertNotNull(repositoryB.getBinding(root.rootId))
            assertEquals(1, repositoryB.getOutbox(root.rootId).size)
            assertEquals(CloudFolderSyncPhase.FAILED, repositoryB.getProgress(root.rootId)?.phase)
            assertFalse(repositoryB.selection().includes(root.rootId))
        } finally {
            database.close()
        }
    }

    @Test
    fun `incoming prompt state survives reload and reappears only for a newer revision`() {
        val rootId = "incoming-root"

        CloudFolderSyncPrefs.markIncomingPromptPending(context, accountA, rootId, revision = 4L)
        assertEquals(setOf(rootId), CloudFolderSyncPrefs.pendingIncomingRootIds(context, accountA))
        assertTrue(CloudFolderSyncPrefs.pendingIncomingRootIds(context, accountB).isEmpty())

        CloudFolderSyncPrefs.dismissIncomingPrompt(context, accountA, rootId, revision = 4L)
        assertTrue(CloudFolderSyncPrefs.pendingIncomingRootIds(context, accountA).isEmpty())

        // Discovery of the same manifest revision is suppressed; a newer
        // manifest revision creates a fresh actionable prompt.
        CloudFolderSyncPrefs.markIncomingPromptPending(context, accountA, rootId, revision = 4L)
        assertTrue(CloudFolderSyncPrefs.pendingIncomingRootIds(context, accountA).isEmpty())
        CloudFolderSyncPrefs.markIncomingPromptPending(context, accountA, rootId, revision = 5L)
        assertEquals(setOf(rootId), CloudFolderSyncPrefs.pendingIncomingRootIds(context, accountA))
    }

    @Test
    fun `snoozed incoming prompt remains suppressed for the same revision`() {
        val rootId = "snoozed-root"

        CloudFolderSyncPrefs.markIncomingPromptPending(context, accountA, rootId, revision = 4L)
        assertEquals(setOf(rootId), CloudFolderSyncPrefs.pendingIncomingRootIds(context, accountA))

        // "Not now" snoozes; the same revision must not be offered again.
        CloudFolderSyncPrefs.snoozeIncomingPrompt(context, accountA, rootId, revision = 4L)
        assertTrue(CloudFolderSyncPrefs.pendingIncomingRootIds(context, accountA).isEmpty())
        assertTrue(CloudFolderSyncPrefs.discoveredIncomingRootIds(context, accountA).contains(rootId))

        CloudFolderSyncPrefs.markIncomingPromptPending(context, accountA, rootId, revision = 4L)
        assertTrue(CloudFolderSyncPrefs.pendingIncomingRootIds(context, accountA).isEmpty())

        // A newer revision is a new decision and re-prompts.
        CloudFolderSyncPrefs.markIncomingPromptPending(context, accountA, rootId, revision = 5L)
        assertEquals(setOf(rootId), CloudFolderSyncPrefs.pendingIncomingRootIds(context, accountA))
    }

    @Test
    fun `forgetting an incoming prompt clears all bookkeeping for the root`() {
        val rootId = "forget-root"
        CloudFolderSyncPrefs.markIncomingPromptPending(context, accountA, rootId, revision = 4L)
        CloudFolderSyncPrefs.forgetIncomingPrompt(context, accountA, rootId)

        assertTrue(CloudFolderSyncPrefs.pendingIncomingRootIds(context, accountA).isEmpty())
        assertTrue(CloudFolderSyncPrefs.discoveredIncomingRootIds(context, accountA).isEmpty())
        // Re-discovery of the same revision re-prompts after a forget.
        CloudFolderSyncPrefs.markIncomingPromptPending(context, accountA, rootId, revision = 4L)
        assertEquals(setOf(rootId), CloudFolderSyncPrefs.pendingIncomingRootIds(context, accountA))
    }

    @Test
    fun `local registration retains device persisted logical root id`() = runTest {
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = CloudFolderSyncRepository(
                context = context,
                accountId = accountA,
                database = database,
                privateDatabase = privateDatabase,
                deviceId = "device-a",
            )
            val binding = repository.registerLocalFolder(
                localUri = "content://tree/books",
                name = "Books",
                rootId = "logical-root-123",
            )

            assertEquals("logical-root-123", binding.rootId)
            assertNotNull(repository.getRoot("logical-root-123"))
            assertNotNull(repository.getBinding("logical-root-123"))
            assertNull(repository.getRoot(cloudFolderRootId("android-saf:content://tree/books")))
        } finally {
            database.close()
        }
    }

    @Test
    fun `conflict records and decisions are account scoped and reset for newer snapshots`() = runTest {
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repositoryA = CloudFolderSyncRepository(
                context = context,
                accountId = accountA,
                database = database,
                privateDatabase = privateDatabase,
                deviceId = "device-a",
            )
            val repositoryB = CloudFolderSyncRepository(
                context = context,
                accountId = accountB,
                database = database,
                privateDatabase = privateDatabase,
                deviceId = "device-b",
            )
            val original = CloudFolderNode(
                nodeId = "book",
                rootId = "conflict-root",
                relativePath = "Book.epub",
                kind = CloudFolderNodeKind.FILE,
                contentHash = "a".repeat(64),
                sizeBytes = 10L,
                revision = 1L,
            )
            val base = CloudFolderManifest(
                root = CloudFolderRoot(rootId = "conflict-root", name = "Books"),
                revision = 1L,
                nodes = listOf(original),
            )
            val local = base.copy(
                revision = 2L,
                nodes = listOf(original.copy(contentHash = "b".repeat(64), revision = 2L)),
            )
            val remote = base.copy(
                revision = 3L,
                nodes = listOf(original.copy(contentHash = "c".repeat(64), revision = 3L)),
            )
            val plan = planCloudFolderSync(base, local, remote)
            assertEquals(1, plan.conflicts.size)
            val conflictId = plan.conflicts.single().conflictId

            repositoryA.reconcileConflicts(plan, now = 10L)
            assertEquals(1, repositoryA.getConflicts("conflict-root").size)
            assertTrue(repositoryB.getConflicts("conflict-root").isEmpty())
            assertTrue(
                repositoryA.resolveConflict(
                    rootId = "conflict-root",
                    conflictId = conflictId,
                    resolution = CloudFolderConflictResolution.KEEP_LOCAL,
                    now = 11L,
                )
            )
            assertEquals(
                CloudFolderConflictResolution.KEEP_LOCAL,
                repositoryA.getConflicts("conflict-root").single().resolution,
            )
            assertTrue(repositoryB.getConflicts("conflict-root").isEmpty())

            val newerLocal = local.copy(
                revision = 4L,
                nodes = listOf(original.copy(contentHash = "d".repeat(64), revision = 4L)),
            )
            val newerPlan = planCloudFolderSync(base, newerLocal, remote)
            repositoryA.reconcileConflicts(newerPlan, now = 20L)
            assertEquals(
                CloudFolderConflictResolution.DEFER,
                repositoryA.getConflicts("conflict-root").single().resolution,
            )
        } finally {
            database.close()
        }
    }

    private fun manifest(rootId: String): CloudFolderManifest = CloudFolderManifest(
        root = CloudFolderRoot(
            rootId = rootId,
            name = "Shared folder",
            createdAt = 1L,
            createdByDeviceId = "device",
        ),
        revision = 1L,
        generatedAt = 1L,
        generatedByDeviceId = "device",
        nodes = listOf(
            CloudFolderNode(
                nodeId = "book",
                rootId = rootId,
                relativePath = "Book.epub",
                kind = CloudFolderNodeKind.FILE,
                sizeBytes = 10L,
                revision = 1L,
                modifiedAt = 1L,
                modifiedByDeviceId = "device",
            )
        ),
    )
}

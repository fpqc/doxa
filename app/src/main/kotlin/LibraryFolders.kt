package io.github.fpqc.doxa

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.AndroidFolderMirrorStore
import io.github.fpqc.doxa.data.LocalSyncUtils
import io.github.fpqc.doxa.search.LibraryContentSearch
import io.github.fpqc.doxa.shared.MAX_SYNCED_FOLDER_COUNT
import io.github.fpqc.doxa.shared.SyncedFolderAddDecision
import io.github.fpqc.doxa.shared.cloudFolderRootId
import io.github.fpqc.doxa.shared.syncedFolderAddDecision
import io.github.fpqc.doxa.shared.withSyncedFolder
import io.github.fpqc.doxa.shared.withSyncedFolderFileTypes
import io.github.fpqc.doxa.shared.withSyncedFolderLocalSync
import io.github.fpqc.doxa.shared.withoutSyncedFolder
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

internal fun loadLibraryFolders(appContext: Context, prefs: SharedPreferences): List<SyncedFolder> =
    SyncedFolderPrefs.loadAndMigrate(prefs) { getDisplayPathFromUri(appContext, it) }

private fun getDisplayPathFromUri(context: Context, uriString: String): String {
    val uri = uriString.toUri()
    val fallbackName = DocumentFile.fromTreeUri(context, uri)?.name ?: "Unknown Folder"
    if (DocumentsContract.isTreeUri(uri) && DocumentsContract.getTreeDocumentId(uri)
            .isNotEmpty()
    ) {
        val documentId = DocumentsContract.getTreeDocumentId(uri)
        val split = documentId.split(":")
        if (split.size > 1) {
            return split[1]
        }
    }
    return fallbackName
}

/** Owns folder registrations and observes only the most recently admitted scan. */
internal class LibraryFolders(
    private val appContext: Context,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<ReaderScreenState>,
    private val bookStore: AndroidBookStore,
    private val folderMirrorStore: AndroidFolderMirrorStore,
    private val search: LibraryContentSearch,
) {
    private val scanFeedback = FolderScanFeedback(state)

    private fun showBanner(message: String, isError: Boolean = false) {
        val delivery = BannerDelivery(message, isError, false)
        state.update { it.copy(bannerDelivery = delivery) }
    }

    fun scanOnStartup() = triggerFolderSyncWorker(metadataOnly = false, showFeedback = false)

    private fun editSyncedFolders(
        change: (List<SyncedFolder>) -> List<SyncedFolder>,
    ): List<SyncedFolder> {
        val folders = SyncedFolderPrefs.update(prefs, state.value.syncedFolders, change)
        state.update { it.copy(syncedFolders = folders) }
        return folders
    }

    fun addSyncedFolder(folderUri: Uri) {
        val currentFolders = state.value.syncedFolders
        when (syncedFolderAddDecision(currentFolders, folderUri.toString())) {
            SyncedFolderAddDecision.LIMIT_REACHED -> {
                showBanner(
                    appContext.getString(R.string.error_folder_limit_reached, MAX_SYNCED_FOLDER_COUNT),
                    isError = true,
                )
                return
            }
            SyncedFolderAddDecision.ALREADY_SYNCED -> {
                showBanner(appContext.getString(R.string.error_folder_already_synced), isError = true)
                return
            }
            SyncedFolderAddDecision.INVALID_URI -> return
            SyncedFolderAddDecision.ALLOWED -> Unit
        }

        scope.launch {
            try {
                appContext.contentResolver.takePersistableUriPermission(
                    folderUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )

                val name = getDisplayPathFromUri(appContext, folderUri.toString())
                val newFolder = SyncedFolder(
                    uriString = folderUri.toString(),
                    name = name,
                    lastScanTime = 0L,
                    allowedFileTypes = ANDROID_SYNCABLE_FILE_TYPES,
                    localSyncEnabled = true,
                    cloudRootId = cloudFolderRootId("android-root:${UUID.randomUUID()}"),
                )
                editSyncedFolders { it.withSyncedFolder(newFolder) }

                triggerFolderSyncWorker(
                    metadataOnly = false,
                    showFeedback = true,
                    targetFolderUriString = newFolder.uriString
                )
                showBanner(appContext.getString(R.string.banner_folder_added, name))

            } catch (e: SecurityException) {
                Timber.e(e, "Failed to take permissions for $folderUri")
                showBanner(appContext.getString(R.string.error_access_folder_permissions), isError = true)
            }
        }
    }

    fun removeSyncedFolder(folder: SyncedFolder) {
        scope.launch {
            ReaderPerfLog.d("FolderRemove request folder=${folder.uriString}")
            SafeWorkManager.cancelUniqueWork(appContext, FolderSyncWorker.WORK_NAME_ONETIME)
            SafeWorkManager.cancelUniqueWork(appContext, MetadataExtractionWorker.WORK_NAME)

            val currentFolders = editSyncedFolders { it.withoutSyncedFolder(folder.uriString) }

            val filesToRemove = bookStore.getFilesBySourceFolder(folder.uriString)
            folderMirrorStore.deleteFilesBySourceFolder(folder.uriString)
            filesToRemove.forEach { search.remove(it.bookId) }
            try {
                appContext.contentResolver.releasePersistableUriPermission(
                    folder.uriString.toUri(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (e: Exception) {
                Timber.w("Failed to release permissions: ${e.message}")
            }

            if (currentFolders.isEmpty()) {
                SafeWorkManager.cancelUniqueWork(appContext, FolderSyncWorker.WORK_NAME)
            }

            showBanner(appContext.getString(R.string.banner_folder_removed))
        }
    }

    fun setFolderLocalSyncEnabled(
        folder: SyncedFolder,
        enabled: Boolean,
        removeSyncDataFolder: Boolean = false
    ) {
        scope.launch {
            val updatedFolder = editSyncedFolders { it.withSyncedFolderLocalSync(folder.uriString, enabled) }
                .firstOrNull { it.uriString == folder.uriString } ?: return@launch

            if (enabled) {
                showBanner(appContext.getString(R.string.banner_folder_local_sync_enabled))
                triggerFolderSyncWorker(
                    metadataOnly = false,
                    showFeedback = true,
                    targetFolderUriString = updatedFolder.uriString
                )
            } else {
                SafeWorkManager.cancelUniqueWork(appContext, FolderSyncWorker.WORK_NAME_ONETIME)
                SafeWorkManager.cancelUniqueWork(appContext, MetadataExtractionWorker.WORK_NAME)

                if (removeSyncDataFolder) {
                    val removed = withContext(Dispatchers.IO) {
                        LocalSyncUtils.deleteSyncDataFolder(appContext, updatedFolder.uriString.toUri())
                    }
                    val message = if (removed) {
                        appContext.getString(R.string.banner_folder_local_sync_disabled_removed_data)
                    } else {
                        appContext.getString(R.string.banner_folder_sync_data_remove_failed)
                    }
                    showBanner(message, isError = !removed)
                } else {
                    showBanner(appContext.getString(R.string.banner_folder_local_sync_disabled))
                }
            }
        }
    }

    fun syncFolderMetadata(showFeedback: Boolean = false) {
        triggerFolderSyncWorker(metadataOnly = true, showFeedback = showFeedback)
    }

    fun scanSyncedFolder() {
        triggerFolderSyncWorker(metadataOnly = false, showFeedback = true)
    }

    private fun triggerFolderSyncWorker(
        metadataOnly: Boolean,
        showFeedback: Boolean,
        targetFolderUriString: String? = null
    ) {
        val allFolders = state.value.syncedFolders
        val folders = if (targetFolderUriString.isNullOrBlank()) {
            allFolders.filter { it.localSyncEnabled && !it.isCloudPlaceholder }
        } else {
            allFolders.filter {
                it.uriString == targetFolderUriString && it.localSyncEnabled && !it.isCloudPlaceholder
            }
        }
        if (folders.isEmpty()) {
            if (showFeedback) {
                showBanner(appContext.getString(R.string.error_no_enabled_folder_sync), isError = true)
            }
            return
        }

        val targetFolderName = targetFolderUriString
            ?.let { target -> allFolders.firstOrNull { it.uriString == target }?.name ?: target }
        ReaderPerfLog.d(
            "FolderSync request folders=${folders.size} target=${targetFolderName ?: "ALL"} " +
                "metadataOnly=$metadataOnly feedback=$showFeedback"
        )

        if (!metadataOnly) {
            SafeWorkManager.cancelUniqueWork(appContext, MetadataExtractionWorker.WORK_NAME)
        }
        val data = androidx.work.Data.Builder()
            .putBoolean(FolderSyncWorker.KEY_METADATA_ONLY, metadataOnly)
            .apply {
                if (!targetFolderUriString.isNullOrBlank()) {
                    putString(FolderSyncWorker.KEY_TARGET_FOLDER_URI, targetFolderUriString)
                }
            }
            .build()

        val request = OneTimeWorkRequestBuilder<FolderSyncWorker>()
            .setInputData(data)
            // Retry timing only; local indexing is offline-capable so no constraints.
            .setBackoffCriteria(
                androidx.work.BackoffPolicy.EXPONENTIAL,
                30L,
                TimeUnit.SECONDS
            )
            .build()

        enqueue(request, metadataOnly, showFeedback)
    }

    private fun enqueue(request: androidx.work.OneTimeWorkRequest, metadataOnly: Boolean, showFeedback: Boolean) {
        val failure = appContext.getString(R.string.error_sync_failed)
        val enqueued = scanFeedback.replace(request.id, showFeedback, failure) {
            SafeWorkManager.enqueueUniqueWork(
                appContext, FolderSyncWorker.WORK_NAME_ONETIME, ExistingWorkPolicy.REPLACE, request
            )
        }
        if (!enqueued) return
        val work = SafeWorkManager.getWorkInfoByIdFlow(appContext, request.id)
        if (work == null) {
            scanFeedback.failed(request.id, failure)
            return
        }

        scope.launch {
            if (!scanFeedback.observe(request.id, requireNotNull(coroutineContext[Job]))) return@launch
            work.filterNotNull().first { info ->
                when (info.state) {
                    WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED -> {
                        val message = if (metadataOnly) R.string.banner_folder_sync_updating
                        else R.string.banner_folder_sync_scanning
                        scanFeedback.running(info.id, appContext.getString(message))
                    }
                    WorkInfo.State.SUCCEEDED -> scanFeedback.succeeded(
                        info.id, loadLibraryFolders(appContext, prefs), System.currentTimeMillis(),
                        appContext.getString(R.string.banner_folder_sync_complete),
                    )
                    WorkInfo.State.FAILED, WorkInfo.State.CANCELLED ->
                        scanFeedback.failed(info.id, appContext.getString(R.string.error_sync_failed))
                    else -> Unit
                }
                if (info.state.isFinished) SafeWorkManager.pruneWork(appContext)
                info.state.isFinished
            }
        }
    }

    fun updateFolderFilters(folder: SyncedFolder, newFilters: Set<FileType>) {
        scope.launch {
            val sanitizedFilters = editSyncedFolders {
                it.withSyncedFolderFileTypes(folder.uriString, newFilters, ANDROID_SYNCABLE_FILE_TYPES)
            }.firstOrNull { it.uriString == folder.uriString }?.allowedFileTypes ?: return@launch

            withContext(Dispatchers.IO) {
                val filesToRemove = bookStore.getFilesBySourceFolder(folder.uriString)
                    .filter { it.type !in sanitizedFilters }

                if (filesToRemove.isNotEmpty()) {
                    Timber.d("Removing ${filesToRemove.size} files that no longer match the filter for folder ${folder.name}")
                    val current = state.value.syncedFolders.firstOrNull { it.uriString == folder.uriString }
                    if (current?.allowedFileTypes != sanitizedFilters) return@withContext
                    val retired = folderMirrorStore.retireFolderBooks(folder.uriString, filesToRemove)
                    retired.forEach { search.remove(it) }
                }
            }
            triggerFolderSyncWorker(
                metadataOnly = false,
                showFeedback = true,
                targetFolderUriString = folder.uriString
            )
        }
    }
}

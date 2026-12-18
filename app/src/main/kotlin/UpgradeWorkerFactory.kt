package io.github.fpqc.doxa

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import io.github.fpqc.doxa.data.SyncWorker
import io.github.fpqc.doxa.feedback.FeedbackWorker
import io.github.fpqc.doxa.paginatedreader.data.BookProcessingWorker
import io.github.fpqc.doxa.pdf.ReflowWorker
import io.github.fpqc.doxa.search.GlobalSearchIndexWorker

// WorkManager persists class names in WorkSpec. Let its default factory
// handle new work and library workers, including unknown names.
internal class UpgradeWorkerFactory : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? = when (workerClassName) {
        "com.aryan.reader.CloudBookDeleteWorker" -> CloudBookDeleteWorker(appContext, workerParameters)
        "com.aryan.reader.CloudFolderSyncWorker" -> CloudFolderSyncWorker(appContext, workerParameters)
        "com.aryan.reader.FolderAnnotationExportWorker" -> FolderAnnotationExportWorker(appContext, workerParameters)
        "com.aryan.reader.FolderSyncWorker" -> FolderSyncWorker(appContext, workerParameters)
        "com.aryan.reader.MetadataExtractionWorker" -> MetadataExtractionWorker(appContext, workerParameters)
        "com.aryan.reader.data.SyncWorker" -> SyncWorker(appContext, workerParameters)
        "com.aryan.reader.feedback.FeedbackWorker" -> FeedbackWorker(appContext, workerParameters)
        "com.aryan.reader.paginatedreader.data.BookProcessingWorker" -> BookProcessingWorker(appContext, workerParameters)
        "com.aryan.reader.pdf.ReflowWorker" -> ReflowWorker(appContext, workerParameters)
        "com.aryan.reader.search.GlobalSearchIndexWorker" -> GlobalSearchIndexWorker(appContext, workerParameters)
        else -> null
    }
}

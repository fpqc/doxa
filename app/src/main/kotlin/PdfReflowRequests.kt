package io.github.fpqc.doxa

import android.content.Context
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.await
import androidx.work.workDataOf
import io.github.fpqc.doxa.pdf.ReflowWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.TimeUnit

/** Only the latest request owns the PDF toolbar and auto-open. Earlier workers may still finish. */
internal class PdfReflowRequests(private val scope: CoroutineScope) {
    private val progress = MutableStateFlow<WorkInfo?>(null)
    val workInfo = progress.asStateFlow()
    private var observer: Job? = null

    fun launch(block: suspend () -> Unit) {
        observer?.cancel()
        progress.value = null
        observer = scope.launch { block() }
    }

    suspend fun generate(context: Context, id: String, uri: Uri, title: String): WorkInfo.State? {
        val manager = SafeWorkManager.getOrNull(context) ?: return null
        val name = "reflow_$id"
        return try {
            val input = workDataOf(
                ReflowWorker.KEY_BOOK_ID to id,
                ReflowWorker.KEY_PDF_URI to uri.toString(),
                ReflowWorker.KEY_ORIGINAL_TITLE to title,
            )
            val request = OneTimeWorkRequestBuilder<ReflowWorker>().setInputData(input)
                .addTag(ReflowWorker.WORK_NAME).addTag("book_$id")
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
                .build()
            // KEEP may discard request.id. Wait for admission before looking up the
            // single worker by name so we never subscribe to a UUID that cannot run.
            manager.enqueueUniqueWork(name, ExistingWorkPolicy.KEEP, request).await()
            observe(manager.getWorkInfosForUniqueWorkFlow(name)).also {
                if (it != null) SafeWorkManager.pruneWork(context)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Timber.w(error, "Failed to generate PDF text view")
            progress.value = null
            null
        } catch (error: LinkageError) {
            Timber.w(error, "PDF text view scheduling unavailable")
            progress.value = null
            null
        }
    }

    internal suspend fun observe(infos: Flow<List<WorkInfo>>): WorkInfo.State? {
        // This unique name is never chained. Missing work after admission can mean pruning.
        val terminal = infos.first { rows ->
            val current = rows.singleOrNull()
            progress.value = current
            current == null || current.state.isFinished
        }
        return terminal.singleOrNull()?.state
    }
}

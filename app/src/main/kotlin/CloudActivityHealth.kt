package io.github.fpqc.doxa

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.github.fpqc.doxa.cloudlibrary.v3.Mode

@Composable
internal fun LibraryProgress(client: PrimaryLibrary) {
    val status = client.status ?: return
    CloudRow(status.title, status.phase, Icons.Default.Info)
    if (client.working) {
        if (status.total > 0) {
            LinearProgressIndicator(
                progress = { (status.done.toFloat() / status.total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        } else LinearProgressIndicator(Modifier.fillMaxWidth())
        CloudRow(cloudText(R.string.cl_lib_cancel), icon = Icons.Default.Close) { client.cancel() }
    } else if (client.manager.provider != null) {
        CloudRow(cloudText(R.string.cl_lib_refresh_library), icon = Icons.Default.Refresh) { client.refresh() }
    }
}

@Composable
internal fun CloudHealthContent(client: PrimaryLibrary, page: CloudPage, go: (CloudPage) -> Unit) {
    if (!client.canManageLibrary) return
    val data = client.index
    val review = client.diagnostics?.takeIf { it.library == client.library }
    val ready = client.manager.provider != null && !client.working
    val issues = (review ?: data)?.problems.orEmpty()
    when (page) {
        CloudPage.HEALTH -> {
            if (client.ui.transfers.active == null) LibraryProgress(client)
            if (review?.incomplete == true) CloudHint(cloudText(R.string.cl_lib_rebuild_incomplete_the_previous_catalog_was_kept_review))
            CloudRow(cloudText(R.string.cl_lib_rebuild_catalog), cloudText(R.string.cl_lib_read_the_library_records_again), Icons.Default.Refresh, enabled = ready) {
                client.refresh(true)
            }
            CloudRow(cloudText(R.string.cl_lib_verify_library), cloudText(R.string.cl_lib_read_and_check_every_book), Icons.Default.Check, enabled = ready) {
                go(CloudPage.VERIFY)
            }
            val summary = when (issues.size) {
                0 -> cloudText(R.string.cl_lib_no_recorded_issues)
                1 -> cloudText(R.string.cl_lib_1_recorded_issue)
                else -> cloudText(R.string.cl_lib_recorded_issues, issues.size)
            }
            CloudRow(cloudText(R.string.cl_lib_library_issues), summary, Icons.Default.Info) { go(CloudPage.ISSUES) }
        }
        CloudPage.VERIFY -> {
            if (data != null) {
                val bytes = remember(data) { data.books.values.sumOf { it.length } }
                val count = data.books.size
                CloudRow(if (count == 1) cloudText(R.string.cl_lib_1_book) else cloudText(R.string.cl_lib_books, count),
                    cloudText(R.string.cl_lib_in_the_last_catalog, Formatter.formatFileSize(LocalContext.current, bytes)), Icons.Default.Cloud)
            }
            CloudHint(cloudText(R.string.cl_lib_check_every_file_against_its_record_no_files))
            if (client.manager.state?.mode == Mode.SFTP)
                CloudHint(cloudText(R.string.cl_lib_personal_sftp_reads_all_bytes_over_your_connection))
            Button({
                client.audit()
                go(CloudPage.HEALTH)
            }, Modifier.fillMaxWidth(), enabled = ready) { Text(cloudText(R.string.cl_lib_start_verification)) }
        }
        CloudPage.ISSUES -> {
            if (client.ui.transfers.active == null) LibraryProgress(client)
            if (issues.isEmpty()) CloudHint(cloudText(R.string.cl_lib_no_recorded_issues_verify_the_library_to_check))
            else CloudHint(cloudText(R.string.cl_lib_keep_the_original_until_recovery_is_confirmed_doxa))
            var limit by remember(issues) { mutableIntStateOf(30) }
            for ((key, problem) in issues.entries.take(limit)) {
                val damaged = review?.recoverable?.get(key)
                CloudRow(cloudDiagnostic(problem), key.take(12), Icons.Default.Info)
                when {
                    damaged != null && client.manager.provider?.profileReader != null ->
                        CloudHint(cloudText(R.string.cl_lib_keep_the_original_review_the_damaged_generation_on))
                    damaged != null && client.manager.provider?.readOnly == false ->
                        CloudRow(cloudText(R.string.cl_lib_recover_as_a_new_book), cloudText(R.string.cl_lib_check_for_a_matching_local_copy), Icons.Default.Refresh,
                            enabled = ready) { client.reviewRecovery(damaged) }
                    review != null && key !in review.books && !key.startsWith("leftover-") ->
                        CloudHint(cloudText(R.string.cl_lib_recovery_blocked_the_library_could_not_verify_this))
                }
            }
            if (issues.size > limit)
                CloudRow(cloudText(R.string.cl_lib_show_more_issues), cloudText(R.string.cl_lib_remaining, issues.size - limit), Icons.Default.ExpandMore) { limit += 30 }
        }
        else -> return
    }
    if (client.checkDamage) {
        AlertDialog(onDismissRequest = { client.checkDamage = false },
            title = { Text(cloudText(R.string.cl_lib_check_damaged_books)) },
            text = { Text(cloudText(R.string.cl_lib_doxa_will_read_affected_books_and_covers_over)) },
            confirmButton = { TextButton({ client.checkDamage = false; client.refresh(true, true) }, enabled = ready) { Text(cloudText(R.string.cl_lib_check_books)) } },
            dismissButton = { TextButton({ client.checkDamage = false }) { Text(cloudText(R.string.cl_lib_cancel)) } })
    } else client.recovery?.let { (plan, row) ->
        AlertDialog(onDismissRequest = { client.recovery = null }, title = { Text(cloudText(R.string.cl_lib_recover_as_a_new_book_7252c)) },
            text = {
                Text(row.displayName + " · " + plan.damaged.key.bookHash.take(12) +
                    cloudText(R.string.cl_lib_doxa_will_upload_a_verified_copy_with_empty),
                    Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton({ client.startFresh(); go(CloudPage.HEALTH) }, enabled = ready) { Text(cloudText(R.string.cl_lib_recover_as_a_new_book)) }
            },
            dismissButton = { TextButton({ client.recovery = null }) { Text(cloudText(R.string.cl_lib_cancel)) } })
    }
}

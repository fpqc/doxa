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
        CloudRow("Cancel", icon = Icons.Default.Close) { client.cancel() }
    } else if (client.manager.provider != null) {
        CloudRow("Refresh library", icon = Icons.Default.Refresh) { client.refresh() }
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
            if (review?.incomplete == true) CloudHint("Rebuild incomplete. The previous catalog was kept. Review the issues before continuing.")
            CloudRow("Rebuild catalog", "Read the library records again", Icons.Default.Refresh, enabled = ready) {
                client.refresh(true)
            }
            CloudRow("Verify library", "Read and check every book", Icons.Default.Check, enabled = ready) {
                go(CloudPage.VERIFY)
            }
            val summary = when (issues.size) {
                0 -> "No recorded issues"
                1 -> "1 recorded issue"
                else -> "${issues.size} recorded issues"
            }
            CloudRow("Review issues", summary, Icons.Default.Info) { go(CloudPage.ISSUES) }
        }
        CloudPage.VERIFY -> {
            if (data != null) {
                val bytes = remember(data) { data.books.values.sumOf { it.length } }
                val count = data.books.size
                CloudRow(if (count == 1) "1 book" else "$count books",
                    Formatter.formatFileSize(LocalContext.current, bytes) + " in the last catalog", Icons.Default.Cloud)
            }
            CloudHint("Check every file against its record. No files will change. Large libraries can take a long time.")
            if (client.manager.state?.mode == Mode.SFTP)
                CloudHint("Personal SFTP reads all bytes over your connection. Data charges may apply.")
            Button({
                client.audit()
                go(CloudPage.HEALTH)
            }, Modifier.fillMaxWidth(), enabled = ready) { Text("Start verification") }
        }
        CloudPage.ISSUES -> {
            if (client.ui.transfers.active == null) LibraryProgress(client)
            if (issues.isEmpty()) CloudHint("No recorded issues. Verify the library to check every file.")
            else CloudHint("Keep the original until recovery is confirmed. Doxa does not delete leftover files automatically.")
            var limit by remember(issues) { mutableIntStateOf(30) }
            for ((key, problem) in issues.entries.take(limit)) {
                val damaged = review?.recoverable?.get(key)
                CloudRow(problem, key.take(12), Icons.Default.Info)
                when {
                    damaged != null && client.manager.provider?.profileReader != null ->
                        CloudHint("Keep the original. Review the damaged generation on the server before replacing it.")
                    damaged != null && client.manager.provider?.readOnly == false ->
                        CloudRow("Recover as a new book", "Check for a matching local copy", Icons.Default.Refresh,
                            enabled = ready) { client.reviewRecovery(damaged) }
                    review != null && key !in review.books && !key.startsWith("leftover-") ->
                        CloudHint("Recovery blocked. The library could not verify this generation and its history.")
                }
            }
            if (issues.size > limit)
                CloudRow("Show more issues", "${issues.size - limit} remaining", Icons.Default.ExpandMore) { limit += 30 }
        }
        else -> return
    }
    if (client.checkDamage) {
        AlertDialog(onDismissRequest = { client.checkDamage = false },
            title = { Text("Check damaged books?") },
            text = { Text("Doxa will read affected books and covers over SFTP to verify library membership. Data charges may apply. Cancel to keep the previous catalog.") },
            confirmButton = { TextButton({ client.checkDamage = false; client.refresh(true, true) }, enabled = ready) { Text("Check books") } },
            dismissButton = { TextButton({ client.checkDamage = false }) { Text("Cancel") } })
    } else client.recovery?.let { (plan, row) ->
        AlertDialog(onDismissRequest = { client.recovery = null }, title = { Text("Recover as a new book?") },
            text = {
                Text(row.displayName + " · " + plan.damaged.key.bookHash.take(12) +
                    "\nDoxa will upload a verified copy with empty history. Positions, annotations and pending changes stay with the old generation. Its files remain under Leftover files.",
                    Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton({ client.startFresh(); go(CloudPage.HEALTH) }, enabled = ready) { Text("Recover as a new book") }
            },
            dismissButton = { TextButton({ client.recovery = null }) { Text("Cancel") } })
    }
}

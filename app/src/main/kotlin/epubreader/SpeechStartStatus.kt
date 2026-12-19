package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal suspend fun awaitSpeechLayout(request: Long, layout: () -> BookPaginator?): BookPaginator? =
    withTimeoutOrNull(30_000) {
        snapshotFlow { layout()?.takeIf { !it.isLoading && it.totalPageCount > 0 } }
            .first { it != null }?.takeIf { ReaderSpeechRequests.valid(request) }
    }

@Composable
internal fun SpeechStartStatus(controller: ReadAloudSyncController, modifier: Modifier, cancel: () -> Unit) {
    val phase = controller.state.phase
    if (phase !is SyncPhase.Waiting && phase !is SyncPhase.Starting) return
    var visible by remember(phase) { mutableStateOf(false) }
    LaunchedEffect(phase) { delay(400); visible = true }
    if (!visible) return
    Surface(modifier.statusBarsPadding().padding(8.dp), shape = MaterialTheme.shapes.extraLarge,
        tonalElevation = 8.dp, shadowElevation = 2.dp) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (phase is SyncPhase.Starting) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(stringResource(if (phase is SyncPhase.Waiting) R.string.tts_wait_for_text
                else R.string.tts_notification_preparing), Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelLarge)
            IconButton(onClick = cancel) { Icon(Icons.Default.Close, stringResource(R.string.action_cancel)) }
        }
    }
}

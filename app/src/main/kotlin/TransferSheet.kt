package io.github.fpqc.doxa

import android.text.format.Formatter
import kotlinx.coroutines.flow.first
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy

@Composable
internal fun TransferBadge(row: TransferView, modifier: Modifier, onDetails: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val reduced = rememberReaderMotionPolicy().reduceMotion
    val finished = row.step == TransferStep.COMPLETE
    val active = row.step == TransferStep.ACTIVE
    val failed = row.step == TransferStep.FAILED
    var arc by remember(row.id) { mutableFloatStateOf(0f) }
    val target by rememberUpdatedState(row.fraction)
    var checked by remember(row.id) { mutableStateOf(false) }
    val scale = remember(row.id) { Animatable(1f) }
    // Keep a single frame clock across samples, phase changes and commit.
    LaunchedEffect(row.id, active || finished, reduced) {
        if (reduced || (!active && !finished)) {
            arc = 0f
            return@LaunchedEffect
        }
        var previous = withFrameNanos { it }
        while (arc < 1f) {
            if (arc >= target) {
                snapshotFlow { target }.first { it > arc }
                previous = withFrameNanos { it }
            }
            val now = withFrameNanos { it }
            val elapsed = ((now - previous) / 1_000_000f).coerceIn(0f, 50f)
            arc = if (target == 1f) minOf(1f, arc + elapsed / TRANSFER_SWEEP_MS)
                else advanceArc(arc, target, elapsed)
            previous = now
        }
    }
    LaunchedEffect(row.id, finished, reduced) {
        checked = false
        if (finished && !reduced) {
            snapshotFlow { arc }.first { it >= 1f }
            scale.snapTo(.55f)
            checked = true
            scale.animateTo(1f, spring(dampingRatio = .62f))
        } else {
            scale.snapTo(1f)
            checked = finished
        }
    }
    val tint = if (checked) colors.primary else colors.onSurfaceVariant
    IconButton(onClick = onDetails, modifier = modifier.size(48.dp).testTag("Transfer_" + row.id)) {
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            if (!checked && !failed) {
                val ring = Modifier.size(32.dp).testTag("TransferRing_" + row.id)
                CircularProgressIndicator(progress = { if (reduced && active) target else if (active || finished) arc else 1f },
                    modifier = ring, strokeWidth = 2.dp,
                    color = if (active || finished) colors.primary else tint.copy(alpha = .32f))
            }
            Icon(when {
                checked -> Icons.Default.DownloadDone
                failed -> Icons.Default.Refresh
                row.upload -> Icons.Default.Upload
                else -> Icons.Default.Download
            }, "Transfers, " + row.title + ", " + row.phase,
                Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value }, tint = tint)
        }
    }
}

@Composable
internal fun TransferSheet(service: LibrarySftp, settings: () -> Unit, dismiss: () -> Unit) {
    val transfers = service.transfers
    val selected = transfers.focus
    val list = transfers.rows.values.sortedBy { if (it.id == selected) -1 else if (it.step == TransferStep.ACTIVE) 0 else 1 }
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Transfers", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            val left = list.count { it.step != TransferStep.COMPLETE }
            Text(if (left == 0) "Up to date" else "$left remaining", style = MaterialTheme.typography.labelLarge)
        }
        LazyColumn(Modifier.weight(1f, fill = false).padding(vertical = 12.dp)) {
            items(list, key = { it.id }) { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (row.upload) Icons.Default.Upload else Icons.Default.Download,
                        if (row.upload) "Upload" else "Download", tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(row.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        val detail = buildString {
                            append(row.phase)
                            if (row.step == TransferStep.ACTIVE && row.total > 0) {
                                append(" · " + Formatter.formatShortFileSize(context, row.bytes))
                                append(" / " + Formatter.formatShortFileSize(context, row.total))
                                if (row.rate > 0) append(" · " + Formatter.formatShortFileSize(context, row.rate) + "/s")
                            }
                        }
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    when (row.step) {
                        TransferStep.ACTIVE -> IconButton({ service.client.cancel() }) {
                            Icon(Icons.Default.Close, "Cancel transfer")
                        }
                        TransferStep.FAILED, TransferStep.WAITING, TransferStep.QUEUED ->
                            if (row.step != TransferStep.QUEUED || !service.client.working)
                                TextButton({
                                    service.client.retryTransfer(row.id)
                                    dismiss()
                                }, enabled = !service.client.working) {
                                    Text(if (row.step == TransferStep.FAILED) "Retry" else "Resume")
                                }
                        TransferStep.COMPLETE -> Icon(Icons.Default.DownloadDone, "Verified")
                    }
                }
            }
        }
        HorizontalDivider()
        TextButton(settings) { Text("Cloud Library settings") }
    }
}

package io.github.fpqc.doxa

import kotlinx.coroutines.flow.first
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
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
            }, cloudText(R.string.cl_lib_transfers, row.title, row.phase),
                Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value }, tint = tint)
        }
    }
}

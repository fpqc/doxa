package io.github.fpqc.doxa

import android.os.SystemClock
import androidx.compose.runtime.*
import io.github.fpqc.doxa.cloudlibrary.v3.Work
import io.github.fpqc.doxa.data.RecentFileItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val TRANSFER_SWEEP_MS = 2200

// Sweep at demo speed when there is a backlog. Ease into sparse samples,
// stopping at the last measured byte count until another sample arrives.
internal fun advanceArc(current: Float, target: Float, elapsedMs: Float): Float {
    val gap = (target - current).coerceAtLeast(0f)
    val step = minOf(elapsedMs / TRANSFER_SWEEP_MS, maxOf(.0005f, gap * elapsedMs / 90f))
    return current + minOf(gap, step)
}

internal enum class TransferStep { QUEUED, ACTIVE, WAITING, FAILED, COMPLETE }

internal data class TransferView(
    val id: String,
    val title: String,
    val upload: Boolean,
    val step: TransferStep = TransferStep.QUEUED,
    val phase: String = if (upload) cloudText(R.string.cl_lib_waiting_to_upload) else cloudText(R.string.cl_lib_waiting_to_download),
    val fraction: Float = 0f,
    val bytes: Long = 0,
    val total: Long = 0,
    val phaseStart: Long = 0,
    val rate: Long = 0,
) {
    fun advance(s: TransferStatus, now: Long): TransferView {
        val f = if (s.total > 0) (s.done.toFloat() / s.total).coerceIn(0f, 1f) else 0f
        val moving = s.payload
        val target = if (moving) f else fraction
        val start = if (phase != s.phase || s.done < bytes) now else phaseStart
        val speed = if (now - start >= 250 && moving)
            s.done * 1000 / (now - start) else 0
        return copy(phase = s.phase, bytes = s.done, total = s.total,
            phaseStart = start, rate = speed, fraction = maxOf(fraction, target))
    }
}

// Visual lifetime only. The durable queue never waits for a ring or a sheet.
internal class TransferDisplay(private val scope: CoroutineScope) {
    val rows = mutableStateMapOf<String, TransferView>()
    // Badge animation and recent activity have independent lifetimes. No persisted titles.
    var recent by mutableStateOf<List<TransferView>>(emptyList())
        private set

    fun clear() {
        rows.clear()
        recent = emptyList()
        active = null
        focus = null
    }

    fun find(id: String?) = id?.let { rows[it] ?: recent.firstOrNull { row -> row.id == it } }

    fun forget(id: String) {
        rows.remove(id)
        recent = recent.filterNot { it.id == id }
    }
    var focus by mutableStateOf<String?>(null)
    var active by mutableStateOf<String?>(null)
        private set
    fun queue(row: RecentFileItem) {
        val id = row.bookId
        if (rows[id]?.step !in listOf(TransferStep.ACTIVE, TransferStep.QUEUED))
            rows[id] = TransferView(id, row.cardTitle(), row.isAvailable)
    }
    fun start(id: String, title: String, work: Work) {
        val now = SystemClock.elapsedRealtime()
        active = id
        rows[id] = TransferView(id, title, work == Work.UPLOAD, TransferStep.ACTIVE,
            cloudText(R.string.cl_lib_checking_library), phaseStart = now)
    }
    fun report(s: TransferStatus) {
        val id = active ?: return
        rows[id]?.let { rows[id] = it.advance(s, SystemClock.elapsedRealtime()) }
    }
    fun queued(row: RecentFileItem) {
        active = null
        rows[row.bookId] = TransferView(row.bookId, row.cardTitle(), row.isAvailable)
    }
    fun stop(reason: String, failed: Boolean = false) {
        val id = active ?: return
        rows[id]?.let { rows[id] = it.copy(step = if (failed) TransferStep.FAILED else TransferStep.WAITING,
            phase = reason, rate = 0) }
        active = null
    }
    fun complete(id: String) {
        active = null
        val row = rows[id] ?: return
        val completed = row.copy(step = TransferStep.COMPLETE, phase = cloudText(R.string.cl_lib_verified), fraction = 1f)
        rows[id] = completed
        recent = listOf(completed) + recent.filterNot { it.id == id }.take(19)
        scope.launch {
            delay(TRANSFER_SWEEP_MS + 600L)
            if (rows[id] === completed) rows.remove(id)
        }
    }
}

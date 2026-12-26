package io.github.fpqc.doxa.pdf

import android.content.Context
import io.github.fpqc.doxa.shared.afterEdit
import androidx.annotation.OptIn
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.tts.TtsPlaybackManager

internal typealias SaveMode = io.github.fpqc.doxa.shared.SaveMode

typealias SearchHighlightMode = io.github.fpqc.doxa.shared.SearchHighlightMode

internal sealed interface HistoryAction {
    data class Add(val pageIndex: Int, val annotation: PdfAnnotation) : HistoryAction
    data class Remove(val items: Map<Int, List<PdfAnnotation>>) : HistoryAction
    /** Paste / duplicate of several strokes in one undoable step. */
    data class AddMany(val pageIndex: Int, val annotations: List<PdfAnnotation>) : HistoryAction
    /** Geometry edit (move / scale / rotate) of existing strokes, restored by id. */
    data class Transform(
        val pageIndex: Int,
        val before: List<PdfAnnotation>,
        val after: List<PdfAnnotation>
    ) : HistoryAction
    /** Color / thickness edit of existing strokes, restored by id. */
    data class StyleChange(
        val pageIndex: Int,
        val before: List<PdfAnnotation>,
        val after: List<PdfAnnotation>
    ) : HistoryAction
}

/** Replaying user history is a new edit, even when restoring a previously deleted stroke. */
internal fun Map<Int, List<PdfAnnotation>>.stampRestoredInk(
    before: Map<Int, List<PdfAnnotation>>,
): Map<Int, List<PdfAnnotation>> = mapValues { (page, strokes) ->
    if (strokes === before[page]) return@mapValues strokes
    val previous = before[page].orEmpty().associateBy { it.id }
    strokes.map { stroke ->
        val old = previous[stroke.id]
        if (old == stroke) stroke
        else stroke.copy(identity = (old?.identity ?: stroke.identity).afterEdit())
    }
}

/** Restore [snapshot] versions (matched by id) into [current] page list. */
internal fun restorePdfAnnotationsById(
    current: List<PdfAnnotation>,
    snapshot: List<PdfAnnotation>
): List<PdfAnnotation> {
    if (snapshot.isEmpty()) return current
    val byId = snapshot.associateBy { it.id }
    return current.map { annotation -> byId[annotation.id] ?: annotation }
}

/**
 * Annotations that [after] no longer holds, matched by id across pages.
 *
 * Undo and redo both edit the visible annotation set, and both have to hand
 * the removed strokes to the sidecar writer: an annotation that merely
 * disappears from memory stays in the persisted file and in any folder sidecar
that already merged it, which is how an undone stroke came back on reopen.
 */
internal fun removedPdfAnnotations(
    before: Map<Int, List<PdfAnnotation>>,
    after: Map<Int, List<PdfAnnotation>>,
): List<PdfAnnotation> = before.entries.flatMap { (page, annotations) ->
    val survivingIds = (after[page] ?: emptyList()).mapTo(HashSet()) { it.id }
    annotations.filterNot { it.id in survivingIds }
}

internal typealias DockLocation = io.github.fpqc.doxa.shared.DockLocation

internal typealias DisplayMode = io.github.fpqc.doxa.shared.PdfDisplayMode

/** Height of the main pen annotation dock; shared so stacked chrome (e.g. a top-docked text dock) can clear it. */
internal val PdfMainDockHeight: Dp = 64.dp

/** Height of the text formatting dock bar; used for drag seeding and floating clamps. */
internal val PdfTextDockHeight: Dp = 48.dp

@OptIn(UnstableApi::class)
@Suppress("unused")
internal fun saveTtsMode(context: Context, mode: TtsPlaybackManager.TtsMode) {
    val prefs = context.getSharedPreferences("reader_prefs", Context.MODE_PRIVATE)
    prefs.edit { putString(TTS_MODE_KEY, mode.name) }
}

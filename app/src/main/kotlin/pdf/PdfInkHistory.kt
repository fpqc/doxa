package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.pdf.data.PdfAnnotation

internal fun replayPdfInk(
    before: Map<Int, List<PdfAnnotation>>,
    action: HistoryAction,
    undo: Boolean,
): Map<Int, List<PdfAnnotation>> {
    val after = before.toMutableMap()
    fun change(page: Int, strokes: List<PdfAnnotation>, add: Boolean) {
        val current = after[page].orEmpty()
        after[page] = if (add) current + strokes else {
            val ids = strokes.mapTo(hashSetOf()) { it.id }
            current.filterNot { it.id in ids }
        }
    }
    fun restore(page: Int, strokes: List<PdfAnnotation>) {
        after[page] = restorePdfAnnotationsById(after[page].orEmpty(), strokes)
    }
    when (action) {
        is HistoryAction.Add -> change(action.pageIndex, listOf(action.annotation), !undo)
        is HistoryAction.AddMany -> change(action.pageIndex, action.annotations, !undo)
        is HistoryAction.Remove -> action.items.forEach { (page, strokes) -> change(page, strokes, undo) }
        is HistoryAction.Transform -> restore(action.pageIndex, if (undo) action.before else action.after)
        is HistoryAction.StyleChange -> restore(action.pageIndex, if (undo) action.before else action.after)
    }
    return after.stampRestoredInk(before)
}

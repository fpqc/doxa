package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.shared.afterEdit
import io.github.fpqc.doxa.shared.pdf.SharedPdfRichTextAlign
import io.github.fpqc.doxa.shared.pdf.sharedPdfSetTextBoxAlignmentState
import io.github.fpqc.doxa.shared.pdf.sharedPdfTextBoxAnnotatedString
import io.github.fpqc.doxa.shared.pdf.sharedPdfToggleTextBoxList
import io.github.fpqc.doxa.shared.pdf.trimmedRichParagraphs
import timber.log.Timber

/** Publish the complete list and its page index together so both renderers see the same edit. */
internal data class PdfViewerTextBoxSurfaceData(
    val all: List<PdfTextBox> = emptyList(),
    val byPage: Map<Int, List<PdfTextBox>> = emptyMap(),
)

/** Compose-observable holder for the text-box snapshots shared by the PDF surfaces. */
internal class PdfViewerTextBoxSurfaceState {
    val data = mutableStateOf(PdfViewerTextBoxSurfaceData())

    private var boxId by mutableStateOf<String?>(null)
    private var cursor by mutableStateOf(TextRange.Zero)
    private var pending by mutableStateOf<TextBoxPendingSelection?>(null)
    private var nextToken = 0L

    fun clearSelection() {
        boxId = null
        pending = null
    }

    fun reportSelection(id: String?, range: TextRange) {
        if (id != boxId) pending = null
        boxId = id
        cursor = range
    }

    fun selectionFor(box: PdfTextBox) = if (box.id == boxId) cursor else TextRange(box.text.length)

    fun pendingFor(id: String?) = if (id != null && id == boxId) pending else null

    fun acknowledge(token: Long) {
        if (pending?.token == token) pending = null
    }

    /**
     * Text-box paragraph ops (Android benchmark, shared-first): same L/C/R +
     * BULLET/NUMBERED semantics as page rich text, applied to the selected box
     * using its last-known cursor selection (falls back to end-of-text).
     *
     * Alignment is a pure paragraph-state update (no text change, no ZWSP
     * anchor): the annotated round-trip cannot represent alignment on empty
     * text and would silently drop it.
     */
    fun applyTextBoxAlignment(
        textBoxes: androidx.compose.runtime.snapshots.SnapshotStateList<PdfTextBox>,
        selectedTextBoxId: String?,
        align: SharedPdfRichTextAlign,
    ) {
        val idx = textBoxes.indexOfFirst { it.id == selectedTextBoxId }
        if (idx < 0) return
        val box = textBoxes[idx]
        val selection = selectionFor(box)
        val paragraphs = sharedPdfSetTextBoxAlignmentState(box.text, box.paragraphs, selection, align)
        Timber.tag(TEXT_BOX_TRACE_TAG).d(
            "dock_align id=${box.id} align=$align sel=$selection textLen=${box.text.length} " +
                "parasIn=${pdfTextBoxTraceParagraphs(box.paragraphs)} " +
                "parasOut=${pdfTextBoxTraceParagraphs(paragraphs)}"
        )
        textBoxes[idx] = box.copy(identity = box.identity.afterEdit(), paragraphs = paragraphs)
    }

    fun applyTextBoxListType(
        textBoxes: androidx.compose.runtime.snapshots.SnapshotStateList<PdfTextBox>,
        selectedTextBoxId: String?,
        type: io.github.fpqc.doxa.shared.pdf.SharedPdfRichListType,
    ) {
        val idx = textBoxes.indexOfFirst { it.id == selectedTextBoxId }
        if (idx < 0) return
        val box = textBoxes[idx]
        val selection = selectionFor(box)
        val annotated = sharedPdfTextBoxAnnotatedString(box.text, box.paragraphs)
        val result = sharedPdfToggleTextBoxList(annotated, selection, type)
        val token = ++nextToken
        Timber.tag(TEXT_BOX_TRACE_TAG).d(
            "dock_list id=${box.id} type=$type selIn=$selection " +
                "textIn=${pdfTextBoxTraceText(box.text)} textOut=${pdfTextBoxTraceText(result.text)} " +
                "selOut=${result.selection} parasOut=${pdfTextBoxTraceParagraphs(result.paragraphs)} " +
                "token=$token"
        )
        textBoxes[idx] = box.copy(identity = box.identity.afterEdit(),
            text = result.text,
            paragraphs = result.paragraphs.trimmedRichParagraphs()
        )
        reportSelection(box.id, result.selection)
        pending = TextBoxPendingSelection(result.selection, token)
    }
}

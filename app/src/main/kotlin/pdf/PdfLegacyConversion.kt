package io.github.fpqc.doxa.pdf

import androidx.compose.ui.unit.IntSize
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.shared.pdf.sharedPdfRichPagesToTextBoxes
import java.util.UUID

/** A retry after a failed second write must find the same boxes, including their identities. */
internal fun legacyBoxReplacement(
    document: GlobalRichDocument,
    layouts: List<PageTextLayout>,
    existing: List<PdfTextBox>,
    pageCount: Int,
    canvas: (Int) -> IntSize,
): List<PdfTextBox> {
    val specs = sharedPdfRichPagesToTextBoxes(document, layouts, canvas)
    // Layouts may still be incomplete or from the previous reflow. The converter strips
    // paragraph whitespace, explicit page breaks and zero-width alignment anchors.
    fun String.content() = filterNot { it.isWhitespace() || it == '\u200B' }
    check(specs.isNotEmpty() && specs.all { it.pageIndex in 0 until pageCount })
    check(specs.joinToString("") { it.text }.content() == document.text.content())

    val prefix = "legacy-" + UUID.nameUUIDFromBytes(document.text.encodeToByteArray()) + "-"
    val previous = existing.filter { it.id.startsWith(prefix) }
    val converted = specs.mapIndexed { index, spec -> buildTextBoxFromSpec(spec, prefix + index) }
    if (previous.isEmpty()) return existing + converted
    // Never overwrite a user edit or automatically retire a partial previous attempt.
    val byId = previous.associateBy { it.id }
    check(previous.size == converted.size && converted.all { box ->
        byId[box.id]?.copy(identity = box.identity) == box
    })
    return existing
}

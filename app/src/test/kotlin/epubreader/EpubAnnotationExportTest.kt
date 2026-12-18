package io.github.fpqc.doxa.epubreader

import android.content.ActivityNotFoundException
import android.net.Uri
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.shared.AnnotationExportDocument
import io.github.fpqc.doxa.shared.AnnotationExportEntry
import io.github.fpqc.doxa.shared.AnnotationExportFormat
import io.github.fpqc.doxa.shared.AnnotationExportFormatter
import io.github.fpqc.doxa.shared.FileType
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EpubAnnotationExportTest {
    private val pending = PendingAnnotationExport()
    private val document = AnnotationExportDocument("Book", FileType.EPUB,
        listOf(AnnotationExportEntry("Opening", "chosen text", note = "note")))
    private val target = Uri.parse("content://test/document")
    private val errors = mutableListOf<Int>()
    private val format = AnnotationExportFormat.TEXT

    @Test fun everyFormatSavesItsSnapshotOnce() {
        for (choice in AnnotationExportFormat.entries) {
            val writes = mutableListOf<Pair<String, Uri>>()
            pending.begin(document, choice, { error("export") }) {
                assertEquals("Book-annotations.${choice.extension}", it)
            }
            pending.begin(document.copy(bookTitle = "Other"), choice, { error("export") }) { error("second picker") }
            pending.finish(target) { text, uri -> writes += text to uri }
            pending.finish(target) { _, _ -> error("duplicate") }
            assertEquals(listOf(AnnotationExportFormatter.render(document, choice) to target), writes)
        }
    }

    @Test fun cancelledPickerDiscardsContentsAndPermitsRetry() {
        pending.begin(document, format, { error("export") }) {}
        pending.finish(null) { _, _ -> error("cancelled") }
        pending.finish(target) { _, _ -> error("stale") }
        var launches = 0
        pending.begin(document, format, { error("export") }) { launches++ }
        assertEquals(1, launches)
    }

    @Test fun missingPickerReportsFailureAndAllowsRetry() {
        pending.begin(document, format, { errors += it }) { throw ActivityNotFoundException() }
        pending.finish(target) { _, _ -> error("stale") }
        var launches = 0
        pending.begin(document, format, { errors += it }) { launches++ }
        assertEquals(listOf(R.string.document_picker_unavailable), errors)
        assertEquals(1, launches)
    }

    @Test fun emptyBookDoesNotOpenPicker() {
        pending.begin(document.copy(entries = emptyList()), format, { errors += it }) { error("picker") }
        assertEquals(listOf(R.string.banner_no_annotations_to_export), errors)
    }
}

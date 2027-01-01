package io.github.fpqc.doxa.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReaderOverflowMenuTest {
    @Test
    fun pdfSectionsPreserveFileCapabilityRules() {
        val nonPdfSections = pdfOverflowMenuSections(
            hiddenTools = setOf(PdfReaderTool.SHARE.name),
            hasHiddenToolbarTools = false,
            effectiveFileType = FileType.CBZ,
        )
        val pdfSections = pdfOverflowMenuSections(
            hiddenTools = emptySet(),
            hasHiddenToolbarTools = true,
            effectiveFileType = FileType.PDF,
            canPrintDocument = true,
        )

        assertFalse(PdfOverflowMenuSection.FILE_ACTIONS in nonPdfSections)
        assertTrue(PdfOverflowMenuSection.HIDDEN_TOOLS in pdfSections)
        assertTrue(PdfOverflowMenuSection.FILE_ACTIONS in pdfSections)
        assertEquals(PdfOverflowMenuSection.FILE_INFO, pdfSections.last())
    }
}

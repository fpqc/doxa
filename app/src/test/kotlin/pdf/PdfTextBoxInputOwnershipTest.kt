package io.github.fpqc.doxa.pdf

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTextBoxInputOwnershipTest {
    @Test
    fun onlySelectedBoxCanRequestFocusAndAcceptInputInEditMode() {
        assertTrue(pdfTextBoxOwnsInput(isEditMode = true, isSelected = true))
        assertFalse(pdfTextBoxOwnsInput(isEditMode = true, isSelected = false))
    }

    @Test
    fun leavingEditModeReleasesInputEvenIfSelectionPersists() {
        assertFalse(pdfTextBoxOwnsInput(isEditMode = false, isSelected = true))
        assertFalse(pdfTextBoxOwnsInput(isEditMode = false, isSelected = false))
    }
}

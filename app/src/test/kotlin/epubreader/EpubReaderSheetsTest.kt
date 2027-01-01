package io.github.fpqc.doxa.epubreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class EpubReaderSheetsTest {
    private val sheets = EpubReaderSheets()

    @Test fun lateFileOrExportDismissalCannotCloseTheNextSheet() {
        sheets.open(EpubSheet.FileInfo)
        val info = requireNotNull(sheets.request(EpubSheet.FileInfo))
        sheets.open(EpubSheet.Export)
        val export = requireNotNull(sheets.request(EpubSheet.Export))
        assertNull(sheets.request(EpubSheet.FileInfo))
        info.dismiss()
        assertSame(export, sheets.request(EpubSheet.Export))
        sheets.open(EpubSheet.Brightness)
        export.dismiss()
        assertEquals(listOf(EpubSheet.Brightness), EpubSheet.entries.filter { sheets.request(it) != null })
    }

    @Test fun pickerFinishingItsHideCannotDismissANewerPicker() {
        sheets.open(EpubSheet.NewTab)
        val old = requireNotNull(sheets.request(EpubSheet.NewTab))
        sheets.open(EpubSheet.NewTab)
        val latest = requireNotNull(sheets.request(EpubSheet.NewTab))
        old.dismiss()
        assertSame(latest, sheets.request(EpubSheet.NewTab))
        latest.dismiss()
        assertNull(sheets.request(EpubSheet.NewTab))
    }

    @Test fun speechTitleEmphasisBelongsOnlyToItsInvocation() {
        sheets.open(EpubSheet.SpeechFromTools)
        val tools = requireNotNull(sheets.request(EpubSheet.SpeechFromTools))
        sheets.open(EpubSheet.Speech)
        tools.dismiss()
        assertNull(sheets.request(EpubSheet.SpeechFromTools))
        assertEquals(EpubSheet.Speech, sheets.request(EpubSheet.Speech)?.sheet)
    }
}

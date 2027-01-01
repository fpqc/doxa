package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PdfActiveFileTest {
    private val uri = "content://library/1"
    private val recent = RecentFileItem("recent", uri, FileType.PDF, "recent.pdf", 1L)
    private val raw = recent.copy(bookId = "raw", displayName = "raw.pdf")
    private val last = recent.copy(bookId = "last", displayName = "last.pdf")

    @Test fun identityInAnyListBeatsUriEvenWhenTheMatchingBookMoved() {
        val moved = last.copy(uriString = "file:///other.pdf", customName = "my title")
        val found = pdfActiveFile(listOf(recent), listOf(raw), listOf(moved), "last", uri)
        assertSame(moved, found)
        assertEquals("last.pdf", found?.displayName)
    }

    @Test fun identityAndUriFallbackKeepTheSameListPrecedence() {
        val alsoRecent = raw.copy(bookId = "recent")
        assertSame(recent, pdfActiveFile(listOf(recent), listOf(alsoRecent), emptyList(), "recent", uri))
        assertSame(recent, pdfActiveFile(listOf(recent), listOf(raw), listOf(last), null, uri))
        assertSame(raw, pdfActiveFile(emptyList(), listOf(raw), listOf(last), "missing", uri))
        assertSame(last, pdfActiveFile(emptyList(), emptyList(), listOf(last), null, uri))
        assertNull(pdfActiveFile(listOf(recent), listOf(raw), listOf(last), null, "other"))
    }
}

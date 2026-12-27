package io.github.fpqc.doxa.epub

import io.github.fpqc.doxa.shared.reader.MobileEpubChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EpubFragmentLookupTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `finds the anchor in a later chapter`() {
        val chapters = listOf(
            chapter("page_1.html", "<p>Contents</p>"),
            chapter("page_2.html", """<h1><a id="_Toc1001"></a>Chapter One</h1>""")
        )

        assertEquals(
            1,
            EpubFragmentLookup.findChapterIndexContainingAnchor(chapters, temp.root.path, "_Toc1001", preferredIndex = 0)
        )
    }

    @Test
    fun `prefers the chapter the link came from`() {
        val chapters = listOf(
            chapter("page_1.html", """<p id="_Toc1001">Contents</p>"""),
            chapter("page_2.html", """<h1><a id="_Toc1001"></a>Chapter One</h1>""")
        )

        assertEquals(
            1,
            EpubFragmentLookup.findChapterIndexContainingAnchor(chapters, temp.root.path, "_Toc1001", preferredIndex = 1)
        )
    }

    @Test
    fun `returns null when no chapter defines the anchor`() {
        val chapters = listOf(chapter("page_1.html", "<p>Contents</p>"))

        assertNull(EpubFragmentLookup.findChapterIndexContainingAnchor(chapters, temp.root.path, "_Toc404", preferredIndex = 0))
    }

    @Test
    fun `reads the chapter file when html content was not kept in memory`() {
        // Extracted EPUB chapters live in files; the reader only loads the current one.
        temp.newFile("page_2.html").writeText("""<h1><a id="_Toc1002"></a>Chapter Two</h1>""")
        val chapters = listOf(
            chapter("page_1.html", "<p>Contents</p>"),
            chapter("page_2.html", "")
        )

        assertEquals(
            1,
            EpubFragmentLookup.findChapterIndexContainingAnchor(chapters, temp.root.path, "_Toc1002", preferredIndex = 0)
        )
    }

    @Test
    fun `archive href components are decoded once and plus is literal`() {
        val result = EpubFragmentLookup.resolveHref(
            "Text/Part A/chapter+1.xhtml",
            "../Notes%20%231+2.xhtml?view=note#fn+%2520",
        )
        assertEquals("Text/Notes #1+2.xhtml" to "fn+%20", result)
        assertEquals("Text/Part A/chapter+1.xhtml" to "fn+2",
            EpubFragmentLookup.resolveHref("Text/Part A/chapter+1.xhtml", "#fn+2"))
    }

    @Test
    fun `a data attribute and wrong case cannot steal an anchor from another chapter`() {
        val chapters = listOf(
            chapter("one.html", """<p data-id="n1" id="N1">Not a match</p>"""),
            chapter("two.html", """<p id="n1">Correct note</p>""")
        )
        assertEquals(1, EpubFragmentLookup.findChapterIndexContainingAnchor(
            chapters, temp.root.path, "n1", preferredIndex = 0,
        ))
    }

    private fun chapter(fileName: String, html: String): EpubChapter = MobileEpubChapter(
        chapterId = fileName,
        absPath = fileName,
        title = fileName,
        htmlFilePath = fileName,
        plainTextContent = "",
        htmlContent = html
    )
}

package io.github.fpqc.doxa.paginatedreader

import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.shared.reader.MobileEpubChapter
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class EpubNoteResolverTest {
    @Test
    fun `noteref targeting a label anchor returns the enclosing note content`() {
        val source = """<p>Text<a epub:type="noteref" href="notes.xhtml#fn1">1</a></p>"""
        val target = """
            <ol>
              <li><a id="fn1" href="chapter.xhtml#ref1">1</a> Actual note content.</li>
            </ol>
        """.trimIndent()

        val result = resolveEpubNoteHtml(source, target, "notes.xhtml#fn1", "fn1")

        assertTrue(result.orEmpty().contains("Actual note content."))
    }

    @Test
    fun `ordinary link containing fn is not treated as a note`() {
        val source = """<p><a href="often.xhtml#part">Continue</a></p>"""
        val target = """<section id="part"><p>Regular chapter content.</p></section>"""

        assertNull(resolveEpubNoteHtml(source, target, "often.xhtml#part", "part"))
    }

    @Test
    fun `semantic footnote target opens without a marked source link`() {
        val source = """<p><a href="#note1">1</a></p>"""
        val target = """<aside id="note1" epub:type="footnote">Semantic note content.</aside>"""

        val result = resolveEpubNoteHtml(source, target, "#note1", "note1")

        assertTrue(result.orEmpty().contains("Semantic note content."))
    }

    @Test
    fun `links in note content resolve against the notes document`() {
        val result = resolveEpubNoteHtml(
            sourceHtml = """<a epub:type="noteref" href="notes/notes.xhtml#n1">1</a>""",
            targetHtml = """<aside id="n1" epub:type="footnote"><a href="../chapter.xhtml#source">Back</a></aside>""",
            href = "notes/notes.xhtml#n1",
            anchor = "n1",
            targetBaseUri = "OEBPS/notes/notes.xhtml"
        )

        val href = org.jsoup.Jsoup.parseBodyFragment(result.orEmpty()).selectFirst("a")?.attr("href")
        assertEquals("OEBPS/chapter.xhtml#source", href)
    }
    @Test
    fun `noteref to a list item shows just that note instead of its enclosing section`() {
        val result = resolveEpubNoteHtml(
            sourceHtml = """<a epub:type="noteref" href="#n2">2</a>""",
            targetHtml = """<section><ol><li id="n1">First</li><li id="n2">Second</li></ol></section>""",
            href = "#n2", anchor = "n2",
        )
        assertEquals("Second", result)
    }

    @Test
    fun `numbered note selects the named chapter even when earlier files reuse the id`() {
        fun chapter(path: String, html: String) = MobileEpubChapter(
            chapterId = path, absPath = path, title = path, htmlFilePath = path,
            plainTextContent = "", htmlContent = html,
        )
        val source = "Text/Part A/chapter+1.xhtml"
        val href = "../Notes%20%231+2.xhtml#fn+1"
        val book = EpubBook(
            fileName = "test.epub", title = "Test", author = "", language = "en", coverImage = null,
            chapters = listOf(
                chapter("Text/notes.xhtml", """<aside id="fn+1" role="doc-footnote">Wrong note</aside>"""),
                chapter(source, """<a role="doc-noteref" href="$href">1</a>"""),
                chapter("Text/Notes #1+2.xhtml", """<p id="fn+1">Right note <a href="Part%20A/chapter+1.xhtml#src">back</a></p>"""),
            )
        )
        val note = resolveReaderFootnoteHtml(book, source, href).orEmpty()
        val doc = org.jsoup.Jsoup.parseBodyFragment(note)
        assertEquals("Right note back", doc.body().text())
        assertEquals("Text/Part%20A/chapter+1.xhtml#src", doc.selectFirst("a")?.attr("href"))
    }
}

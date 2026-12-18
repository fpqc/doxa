package io.github.fpqc.doxa.epub

import androidx.compose.ui.unit.Constraints
import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.epub.source.sourceHtml
import io.github.fpqc.doxa.epub.source.publishHtmlSource
import io.github.fpqc.doxa.shared.docparse.SharedDocumentOutline
import io.github.fpqc.doxa.epub.source.PlainTextSource
import io.github.fpqc.doxa.epub.source.SourceDocumentWriter
import io.github.fpqc.doxa.paginatedreader.ConditionalSource
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceImportTest {
    @get:Rule val temp = TemporaryFolder()

    private fun EpubBook.source(): String {
        val spine = requireNotNull(sourceSpine)
        assertTrue(spine.navigation.isEmpty())
        return File(extractionBasePath, spine.files.single().contentPath).readText()
    }

    @Test fun physicalBuffersNeverChangeTextRunsOrSentenceIds() = runBlocking {
        val lines = listOf("First.  <tag> &", "a🚲b".repeat(3000), "", "Last.")
        val sources = listOf(1, 7, 8192, 65536).map { size ->
            val dir = temp.newFolder()
            val spine = SourceDocumentWriter(dir, size).use {
                val body = PlainTextSource(it, "", "<p>")
                lines.forEach(body::line)
                body.finish("Book")
            }
            val html = File(dir, spine.files.single().contentPath).readText()
            val parsed = ConditionalSource.compile(html, emptyList())
            assertTrue(parsed.text.contains("a🚲b"))
            val logical = indexSource(0, "en", parsed.text, 4096, 2)
            Triple(spine to html, parsed.project(Constraints()), logical.sentences)
        }
        assertEquals(1, sources.distinct().size)
    }

    @Test fun forcedSplitInsideTxtParagraphDoesNotBecomeSourceBreak() = runBlocking {
        val importer = SingleFileImporter(RuntimeEnvironment.getApplication())
        val id = temp.newFolder().name
        val first = "abc  ".repeat(27000)
        suspend fun open(text: String) = importer.importSingleFile(
            text.byteInputStream(), FileType.TXT, "Forced.txt", id)
        val book = open("$first\n<continued>&\n\nEnd.")
        assertTrue(book.chapters.size > 1)
        val live = book.forNativeReading()
        assertEquals("doxa-source.html", live.chapters.single().htmlFilePath)
        assertEquals(live.chapters, live.chaptersForPagination)
        assertEquals(live.chapters, open("").forNativeReading().chapters)
        val html = book.source()
        val paragraphs = Jsoup.parse(html).select("p")
        assertEquals(2, paragraphs.size)
        assertEquals("$first\n<continued>&", paragraphs.first()!!.wholeText())
        assertEquals(html, open("").source())
        assertTrue(File(book.extractionBasePath, book.sourceSpine!!.files.single().path).delete())
        assertTrue(open("Rebuilt.").source().contains("Rebuilt."))
    }

    @Test fun odtListSpanningStorageFilesKeepsItsParent() = runBlocking {
        val xml = """<office:document-content xmlns:office="urn:office" xmlns:text="urn:text">
            <office:body><office:text><text:list><text:list-item>
            <text:p>${"one ".repeat(17000)}</text:p></text:list-item>
            <text:list-item><text:p>Two</text:p></text:list-item></text:list>
            </office:text></office:body></office:document-content>"""
        val book = OdtParser(RuntimeEnvironment.getApplication()).createOdtBook(
            xml.byteInputStream(), "list", "list.fodt", true, extractionDirOverride = temp.newFolder())
        assertTrue(book.chapters.size > 1)
        assertEquals("doxa-source.html", book.forNativeReading().chapters.single().htmlFilePath)
        val items = Jsoup.parse(book.source()).select("ul > li > p")
        assertEquals(2, items.size)
        assertEquals("Two", items.last()!!.text())
    }

    @Test fun incompleteWriteDoesNotReplaceCommittedFile() {
        val dir = temp.newFolder()
        val file = SourceDocumentWriter(dir).use {
            it.begin("")
            it.append("<p>Good</p>")
            File(dir, it.finish("Book").files.single().path)
        }
        SourceDocumentWriter(dir).use { it.begin(""); it.append("incomplete") }
        assertEquals(file, dir.listFiles()!!.single())
        assertTrue(file.readText().contains("Good"))
    }

    @Test fun canonicalHtmlPreservesInlineTextAndDropsActiveContentOnColdAndWarmReads() = runBlocking {
        val importer = SingleFileImporter(RuntimeEnvironment.getApplication())
        val id = temp.newFolder().name
        suspend fun open(text: String) = importer.importSingleFile(
            text.byteInputStream(), FileType.HTML, "input.html", id)
        val long = "abcde".repeat(30000)
        val book = open("""<html><head><style>em { color: red }</style></head><body>
            <p><em id="mark">$long</em><script>bad()</script></p><page-break></page-break>
            <p onclick="bad()"><a href="#mark">back</a></p></body></html>""")
        val html = book.source()
        assertFalse(html.contains("bad()"))
        val doc = Jsoup.parse(html)
        assertEquals(long, doc.selectFirst("em")!!.wholeText())
        assertEquals("#mark", doc.selectFirst("a")!!.attr("href"))
        assertTrue(doc.selectFirst("p.doxa-import-break")!!.text().contains("back"))
        assertEquals(html, open("").source())
        assertFalse(File(book.extractionBasePath).listFiles()!!.any { it.name.endsWith(".partial") })
    }

    @Test fun officeHeadingTargetsStayInOneSourceAcrossDifferentSliceSizes() {
        val raw = "<h1>First</h1><p>before</p><h2 id='sub'>Inside</h2><p>after</p><h1>Next</h1>"
        val importer = SingleFileImporter(RuntimeEnvironment.getApplication())
        val results = listOf(16, 4096).map { limit ->
            val dir = temp.newFolder()
            val outline = SharedDocumentOutline.split(raw, limit)
            val spine = outline.sourceHtml(dir).publishHtmlSource(dir, "Doc", outline, importer::sanitizeDocument, 256000)
            val source = spine.files.single()
            val html = File(dir, source.path).readText()
            val parsed = ConditionalSource.compile(html, emptyList())
            assertEquals(listOf(0, 1, 0), spine.navigation.map { it.depth })
            for (row in spine.navigation) {
                assertEquals(source.path, row.absolutePath)
                assertTrue(parsed.text.startsWith(row.label, parsed.anchors.getValue(row.fragmentId!!)))
            }
            spine to html
        }
        assertEquals(results.first(), results.last())
    }
}

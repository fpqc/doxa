package com.aryan.reader.epub

import androidx.compose.ui.unit.Constraints
import com.aryan.reader.FileType
import com.aryan.reader.epub.source.PlainTextSource
import com.aryan.reader.epub.source.SourceDocumentWriter
import com.aryan.reader.paginatedreader.ConditionalSource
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
}

package io.github.fpqc.doxa.epub

import android.content.Context
import io.github.fpqc.doxa.FileType
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ImportedHtmlTest {
    @get:Rule val temp = TemporaryFolder()

    private suspend fun importHtml(html: String): EpubBook {
        val context = mockk<Context>()
        every { context.cacheDir } returns temp.root
        return SingleFileImporter(context).importSingleFile(
            html.byteInputStream(), FileType.HTML, "test.html", "test",
        )
    }

    @Test fun mixedCaseStyleClosingKeepsBodyAndChapterCss() = runTest {
        val book = importHtml("""
            <html><head><title>The title</title>
            <STYLE>
            p { color: red; }
            </STYLE>
            </head>
            <body><p>Still reading</p></body></html>
        """.trimIndent())
        val root = File(book.extractionBasePath)
        val chapter = File(root, book.chapters.single().htmlFilePath).readText()
        val source = File(root, requireNotNull(book.sourceSpine).files.single().contentPath).readText()
        for (html in listOf(chapter, source)) {
            val page = Jsoup.parse(html)
            assertEquals("Still reading", page.body().text())
            assertTrue(page.select("style").first()!!.data().contains("p { color: red; }"))
        }
    }

    @Test fun compactHeadAndScriptDoNotConsumeLaterTextOrInjectBreaks() = runTest {
        val book = importHtml("""
            <html><head><meta charset="utf-8"><meta name="author" content="Author">
            <style>p { color: red }</style></head><body><p>Before</p>
            <script>const s = "<page-break></page-break>"</script><p>After</p>
            <PAGE-BREAK></PAGE-BREAK><p>Second</p></body></html>
        """.trimIndent())
        assertEquals("Author", book.author)
        assertEquals(2, book.chapters.size)
        val first = book.chapters.first().plainTextContent
        assertTrue("before", first.contains("Before"))
        assertTrue("after", first.contains("After"))
        assertEquals("Second", book.chapters.last().plainTextContent.trim())
        val source = File(book.extractionBasePath, requireNotNull(book.sourceSpine).files.single().contentPath)
        val page = Jsoup.parse(source, "UTF-8")
        assertEquals("Before After Second", page.body().text())
        assertEquals("Second", page.select(".doxa-import-break").text())
    }

    @Test fun quotedAnglesAndSurrogatePairsCanCrossTheBudget() {
        val parts = mutableListOf<String>()
        val writer = ImportedHtmlChapters({ parts.add(it) }, limit = 24)
        val image = """<img title="> quoted" src="a.png">"""
        writer.append("123456789").append(image)
        writer.append("x".repeat(23)).append("🚲").append("Tail")
        writer.flush()
        assertEquals(listOf("123456789$image", "x".repeat(23) + "🚲", "Tail"), parts)
    }
}

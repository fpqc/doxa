package io.github.fpqc.doxa.epub

import android.graphics.Bitmap
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OdtImportTest {
    @get:Rule val temp = TemporaryFolder()
    private val parser get() = OdtParser(RuntimeEnvironment.getApplication())
    private val meta = "<office:meta><dc:title>Title</dc:title><dc:creator>Author</dc:creator><dc:subject>Private</dc:subject></office:meta>"
    private val styles = """<style:style style:name="S"><style:text-properties fo:font-weight="bold" fo:font-style="italic"/></style:style>"""
    private val content = """<office:body><office:text><text:p>Hello <text:span text:style-name="S">reader</text:span>
        <math:math><math:mi>x</math:mi></math:math></text:p></office:text></office:body>"""

    private fun archive(): ByteArray {
        val data = ByteArrayOutputStream()
        ZipOutputStream(data).use { zip ->
            fun entry(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            entry("meta.xml", meta)
            entry("content.xml", content)
            entry("styles.xml", styles)
            entry("Pictures/example.png", "picture")
            zip.putNextEntry(ZipEntry("Thumbnails/thumbnail.png"))
            Bitmap.createBitmap(3, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, zip)
        }
        return data.toByteArray()
    }

    @Test fun styleAndMathSurviveBothFormatsWithoutMetadataInTheBody() = runBlocking {
        for (flat in listOf(false, true)) {
            val dir = temp.newFolder()
            val bytes = if (flat) "<office:document>$meta$styles$content</office:document>".toByteArray() else archive()
            val book = parser.createOdtBook(bytes.inputStream(), "one", "one.odt", flat, extractionDirOverride = dir)
            assertEquals("Title", book.title)
            assertEquals("Author", book.author)
            for (file in listOf(book.chapters.single().htmlFilePath, "doxa-source.html")) {
                val doc = Jsoup.parse(File(dir, file).readText())
                assertEquals("reader", doc.select("b > i").text())
                assertEquals("x", doc.select("math > mi").text())
                assertFalse(doc.body().text().contains("Private"))
                assertTrue(doc.select("script").isEmpty())
            }
        }
    }

    @Test fun metadataOnlyReturnsThumbnailWithoutExtractingAssets() = runBlocking {
        val dir = temp.newFolder()
        val book = parser.createOdtBook(archive().inputStream(), "one", "one.odt", false, false, dir)
        assertEquals(3, book.coverImage?.width)
        assertTrue(book.chapters.isEmpty())
        assertNull(book.sourceSpine)
        assertTrue(dir.listFiles()!!.isEmpty())
        assertEquals("Title", book.title)
    }

    @Test fun cancelledReadClosesInputAndDoesNotCommitSource() = runBlocking {
        val dir = temp.newFolder()
        lateinit var job: Job
        var closed = false
        val input = object : ByteArrayInputStream(content.toByteArray()) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                job.cancel()
                return super.read(b, off, len)
            }
            override fun close() { closed = true }
        }
        job = launch(start = CoroutineStart.LAZY) {
            parser.createOdtBook(input, "one", "one.fodt", true, extractionDirOverride = dir)
        }
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(closed)
        assertFalse(File(dir, "doxa-source.html").exists())
        assertFalse(dir.listFiles()!!.any { it.extension == "partial" })
    }
}

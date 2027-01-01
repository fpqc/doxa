package io.github.fpqc.doxa.epub

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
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
@Config(sdk = [35], manifest = Config.NONE)
class Fb2SectionsTest {
    @get:Rule val temp = TemporaryFolder()

    private val fixture = """
        <FictionBook>
          <description>
            <title-info>
              <author><first-name>Jane</first-name><last-name>Doe</last-name></author>
              <author><first-name>Jill</first-name><last-name>Smith</last-name></author>
              <book-title>Original</book-title>
              <annotation><p>Metadata only</p></annotation>
            </title-info>
            <document-info><author><first-name>Encoder</first-name></author></document-info>
          </description>
          <body><section><title><p>A &amp; B</p></title>
            <p><strong>One</strong> <emphasis>two</emphasis></p>
            <section><title><p>Child</p></title><p>Second</p></section>
          </section></body>
        </FictionBook>
    """.trimIndent()

    private fun parse(zipped: Boolean, content: Boolean = true): EpubBook = runBlocking {
        val bytes = if (zipped) ByteArrayOutputStream().also { stream ->
            ZipOutputStream(stream).use { zip ->
                zip.putNextEntry(ZipEntry("notes.txt"))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("book.FB2"))
                zip.write(fixture.toByteArray())
                zip.closeEntry()
            }
        }.toByteArray() else fixture.toByteArray()
        Fb2Parser(RuntimeEnvironment.getApplication()).createFb2Book(
            bytes.inputStream(), "book", if (zipped) "book.fb2.zip" else "book.fb2",
            parseContent = content, extractionDirOverride = temp.newFolder(),
        )
    }

    private fun checkChapters(book: EpubBook) {
        assertEquals(listOf("A & B", "Child"), book.chapters.map { it.title })
        assertEquals("Jane Doe, Jill Smith", book.author)
        val first = File(book.extractionBasePath, book.chapters.first().htmlFilePath)
        assertEquals("One two", Jsoup.parse(first, "UTF-8").select("body > p").text())
        assertEquals(2, requireNotNull(book.sourceSpine).files.size)
    }

    @Test fun plainBodyOmitsMetadataParagraphs() = checkChapters(parse(false))
    @Test fun zippedBodyOmitsMetadataParagraphs() = checkChapters(parse(true))

    @Test fun metadataOnlyWritesNoChapters() {
        val book = parse(true, false)
        assertEquals("Jane Doe, Jill Smith", book.author)
        assertEquals("Original", book.title)
        assertTrue(book.chapters.isEmpty())
        assertTrue(File(book.extractionBasePath).listFiles().orEmpty().isEmpty())
    }
}

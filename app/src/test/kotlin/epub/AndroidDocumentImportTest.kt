package io.github.fpqc.doxa.epub

import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.shared.parseSharedDocumentXmlMetadata
import io.github.fpqc.doxa.shared.sharedDocumentMetadataArchivePath
import kotlinx.coroutines.test.runTest
import org.jsoup.Jsoup
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class AndroidDocumentImportTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun odtMetadataAndReadingTextComeFromSeparateEntries() = runTest {
        val file = temp.newFile("sample.odt")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.text(
                "meta.xml",
                """
                <office:document-meta xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                    xmlns:dc="http://purl.org/dc/elements/1.1/">
                  <office:meta>
                    <dc:title>Portable ODT</dc:title>
                    <dc:creator>Open Author</dc:creator>
                  </office:meta>
                </office:document-meta>
                """.trimIndent()
            )
            zip.text(
                "content.xml",
                """
                <office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
                    xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0">
                  <office:body>
                    <office:text>
                      <text:h text:outline-level="1">ODT Heading</text:h>
                      <text:p>Hello from ODT.</text:p>
                      <text:list><text:list-item><text:p>First item</text:p></text:list-item></text:list>
                    </office:text>
                  </office:body>
                </office:document-content>
                """.trimIndent()
            )
        }

        // MetadataExtractionWorker reads meta.xml separately from the reader.
        val metadata = ZipFile(file).use { zip ->
            val path = requireNotNull(sharedDocumentMetadataArchivePath(FileType.ODT))
            zip.getInputStream(zip.getEntry(path)).bufferedReader().use {
                parseSharedDocumentXmlMetadata(it.readText())
            }
        }
        assertEquals("Portable ODT", metadata.title)
        assertEquals("Open Author", metadata.author)

        val book = file.inputStream().use {
            OdtParser(RuntimeEnvironment.getApplication()).createOdtBook(
                it, "odt", file.name, isFlat = false, extractionDirOverride = temp.newFolder()
            )
        }
        val text = book.chapters.single().plainTextContent
        assertTrue(text.contains("ODT Heading"))
        assertTrue(text.contains("Hello from ODT."))
        val html = File(book.extractionBasePath, book.chapters.single().htmlFilePath).readText()
        assertEquals("First item", Jsoup.parse(html).select("ul li").text())
    }

    @Test
    fun fb2SectionsRetainTitlesAndSeparateText() = runTest {
        val xml = """
            <FictionBook xmlns:l="http://www.w3.org/1999/xlink">
              <description>
                <title-info>
                  <author><first-name>Ada</first-name><last-name>Byron</last-name></author>
                  <book-title>Portable FB2</book-title>
                </title-info>
              </description>
              <body>
                <section>
                  <title><p>First Section</p></title>
                  <p>Hello from <strong>FB2</strong>.</p>
                  <image l:href="#illustration.png"/>
                </section>
                <section>
                  <title><p>Second Section</p></title>
                  <p>Another paragraph.</p>
                </section>
              </body>
              <binary id="illustration.png" content-type="image/png">AQID</binary>
            </FictionBook>
        """.trimIndent()
        val book = xml.byteInputStream().use {
            Fb2Parser(RuntimeEnvironment.getApplication()).createFb2Book(
                it, "fb2", "sample.fb2", extractionDirOverride = temp.newFolder()
            )
        }
        assertEquals("Portable FB2", book.title)
        assertEquals("Ada Byron", book.author)
        assertEquals(listOf("First Section", "Second Section"), book.chapters.map { it.title })
        assertTrue(book.chapters.first().plainTextContent.contains("Hello from FB2."))
        assertTrue(book.chapters.last().plainTextContent.contains("Another paragraph."))
        val first = Jsoup.parse(File(book.extractionBasePath, book.chapters.first().htmlFilePath).readText())
        assertEquals("FB2", first.select("b").text())
        val image = first.select("img").single().attr("src")
        assertEquals(book.images.single().absPath, image)
        assertArrayEquals(byteArrayOf(1, 2, 3), File(book.extractionBasePath, image).readBytes())
    }

    private fun ZipOutputStream.text(path: String, value: String) {
        putNextEntry(ZipEntry(path))
        write(value.toByteArray())
        closeEntry()
    }
}

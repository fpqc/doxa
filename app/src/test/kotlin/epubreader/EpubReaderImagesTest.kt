package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.EpubChapter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertSame
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EpubReaderImagesTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun pickerResultAfterRecreationResolvesOnlyTheRequestedImage() = runTest {
        val root = temp.newFolder("picker")
        val book = epubBook(root, listOf(chapter(path = "index.xhtml", title = "One")))
        writeFile(root, "index.xhtml", """<img src="a.png"/><img src="b.png"/>""")
        val original = EpubDrawerImages(book)
        original.loadIfNeeded(open = true, hidden = false)
        val requested = original.visible(false).last()
        val recreated = EpubDrawerImages(book)
        assertEquals(requested, recreated.resolveDownload(requested.id))
        writeFile(root, "index.xhtml", """<img src="a.png"/><img src="changed.png"/>""")
        assertEquals(null, recreated.resolveDownload(requested.id))
    }

    @Test
    fun drawerCanRevealImagesAfterOpeningHiddenAndHideThemAgain() = runTest {
        val root = temp.newFolder("visibility")
        val drawer = EpubDrawerImages(epubBook(root, listOf(chapter(path = "index.xhtml", title = "One"))))
        drawer.loadIfNeeded(open = false, hidden = false)
        drawer.loadIfNeeded(open = true, hidden = true)
        writeFile(root, "index.xhtml", """<img src="cover.png" alt="Cover"/>""")
        drawer.loadIfNeeded(open = true, hidden = false)
        val images = drawer.visible(hidden = false)
        assertEquals("Cover", images.single().displayTitle)
        assertEquals(emptyList<EpubReaderImageReference>(), drawer.visible(hidden = true))
        drawer.loadIfNeeded(open = true, hidden = false)
        assertSame(images, drawer.visible(hidden = false))
    }

    @Test
    fun `readerImageReferencesForDrawer extracts images in reading order with chunk targets`() = runTest {
        val root = temp.newFolder("book")
        val imageFile = File(root, "OPS/Images/cover.png").apply {
            parentFile?.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val firstImage = """<p>Intro <img id="cover" src="../Images/cover.png" alt="Cover art" width="640" height="480"/></p>"""
        val filler = (1..20).joinToString(separator = "") { "<p>Paragraph $it</p>" }
        writeFile(
            root,
            "OPS/Text/chapter.xhtml",
            "<html><body>$firstImage$filler<img src=\"../Images/cover.png\" alt=\"Second cover\"/></body></html>"
        )
        val book = epubBook(
            root,
            listOf(chapter(path = "OPS/Text/chapter.xhtml", title = "Chapter One"))
        )

        val images = book.readerImageReferencesForDrawer()

        assertEquals(2, images.size)
        assertEquals("Cover art", images[0].displayTitle)
        assertEquals(imageFile.canonicalPath, images[0].sourcePath)
        assertEquals(0, images[0].ordinalInChapter)
        assertEquals(640, images[0].intrinsicWidth)
        assertEquals(480, images[0].intrinsicHeight)
        assertEquals(1, images[1].ordinalInChapter)
        assertEquals("Chapter One", images[1].chapterTitle)
    }

    @Test
    fun `readerImageReference supports data uri download bytes and safe names`() = runTest {
        val root = temp.newFolder("data-uri")
        val book = epubBook(
            root,
            listOf(
                chapter(
                    path = "chapter.xhtml",
                    title = "Inline",
                    htmlContent = """<html><body><img src="data:image/png;base64,SGk=" alt="bad/name"/></body></html>"""
                )
            )
        )

        val image = book.readerImageReferencesForDrawer().single()

        assertEquals("bad_name.png", image.suggestedDownloadFileName())
        assertEquals("image/png", image.mimeType())
        assertArrayEquals("Hi".toByteArray(), image.readDownloadBytes())
    }

    @Test
    fun `name type and filename all derive from the resolved source`() {
        // Parity item B9. These three used to read different fields: the name preferred
        // `originalSource` while the extension and MIME preferred `sourcePath`, so one
        // image could be named after one source and typed from another. With a real
        // percent-encoded src that mismatch is user-visible in the drawer's download row.
        // The resolver percent-decodes, so the two spellings genuinely differ in the
        // file name the user is shown: "cover%20art.png" vs "cover art.png".
        val reference = EpubReaderImageReference(
            id = "img",
            index = 0,
            sourcePath = "/books/OEBPS/Images/cover art.png",
            originalSource = "Images/cover%20art.png",
            altText = null,
            chapterIndex = 0,
            chapterTitle = "One",
            elementId = null,
            ordinalInChapter = 0,
            intrinsicWidth = null,
            intrinsicHeight = null,
        )

        assertEquals("cover art.png", reference.sourceName())
        assertEquals("image/png", reference.mimeType())
        // One base, one extension — they cannot disagree now.
        assertEquals("cover art.png", reference.suggestedDownloadFileName())
    }

    @Test
    fun `mime type and download name follow a data uri with no file extension`() {
        val reference = EpubReaderImageReference(
            id = "img",
            index = 0,
            sourcePath = "data:image/gif;base64,R0lG",
            originalSource = "data:image/gif;base64,R0lG",
            altText = "Spinner",
            chapterIndex = 0,
            chapterTitle = "One",
            elementId = null,
            ordinalInChapter = 0,
            intrinsicWidth = null,
            intrinsicHeight = null,
        )

        assertEquals("image/gif", reference.mimeType())
        assertEquals("Spinner.gif", reference.suggestedDownloadFileName())
        assertEquals(null, reference.sourceName())
    }

    private fun writeFile(root: File, relativePath: String, content: String) {
        val file = File(root, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(content)
    }

    private fun epubBook(root: File, chapters: List<EpubChapter>): EpubBook =
        EpubBook(
            fileName = "book.epub",
            title = "Book",
            author = "Author",
            language = "en",
            coverImage = null,
            chapters = chapters,
            extractionBasePath = root.absolutePath
        )

    private fun chapter(
        path: String,
        title: String,
        htmlContent: String = ""
    ): EpubChapter =
        EpubChapter(
            chapterId = path,
            absPath = path,
            title = title,
            htmlFilePath = path,
            plainTextContent = "",
            htmlContent = htmlContent
        )
}

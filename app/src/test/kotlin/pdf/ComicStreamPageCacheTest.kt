package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.opds.OpdsStreamReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ComicStreamPageCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val reference = OpdsStreamReference(
        id = "Aa", count = 2, urlTemplate = "https://example.org/{pageNumber}", catalogId = "one",
    )
    private fun decode(bytes: ByteArray) = bytes.decodeToString().takeIf { it == "pixels" }

    @Test fun cachedPagesBelongToOneBookCatalogAndTemplate() {
        val file = comicStreamPageFile(folder.root, reference, 0)
        assertEquals(reference.id.hashCode(), "BB".hashCode())
        assertNotEquals(file, comicStreamPageFile(folder.root, reference.copy(id = "BB"), 0))
        assertNotEquals(file, comicStreamPageFile(folder.root, reference.copy(catalogId = "two"), 0))
        assertNotEquals(file, comicStreamPageFile(folder.root, reference.copy(urlTemplate = "other"), 0))
        assertNotEquals(file, comicStreamPageFile(folder.root, reference, 1))
    }

    @Test fun retryBadCacheAndNeverPersistLoginPage() {
        val file = comicStreamPageFile(folder.root, reference, 0)
        assertNull(loadComicStreamPage(file, ::decode) { "<html>login</html>".toByteArray() })
        assertFalse(file.exists())
        file.writeText("truncated")
        assertEquals("pixels", loadComicStreamPage(file, ::decode) { "pixels".toByteArray() })
        assertEquals("pixels", loadComicStreamPage(file, ::decode) { error("cache miss") })
        assertEquals(listOf(file), folder.root.listFiles()!!.toList())
    }

    @Test fun cacheWriteFailureDoesNotHidePage() {
        val file = File(folder.newFile("not-a-directory"), "page.img")
        assertEquals("pixels", loadComicStreamPage(file, ::decode) { "pixels".toByteArray() })
    }

    @Test fun macResourceForksDoNotCountAsComicPages() = runBlocking {
        val archive = folder.newFile("comic.cbz")
        ZipOutputStream(archive.outputStream()).use { zip ->
            for (name in listOf("__MACOSX/1.jpg", "book/._1.jpg", "book/1.JPG", "2.png")) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(1)
                zip.closeEntry()
            }
        }
        ArchiveDocumentWrapper(archive).use { assertEquals(2, it.getPageCount()) }
    }
}

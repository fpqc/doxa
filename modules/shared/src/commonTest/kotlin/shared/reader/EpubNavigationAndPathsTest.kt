package io.github.fpqc.doxa.shared.reader

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EpubNavigationAndPathsTest {
    @Test
    fun nestedNavigationInheritsFirstTargetAndDecodesFragments() {
        val manifest = listOf(
            MobileEpubManifestItem("toc", "OPS/nav/nav.xhtml", "application/xhtml+xml", "scripted nav"),
            MobileEpubManifestItem("chapter", "OPS/book.xhtml", "application/xhtml+xml", ""),
        )
        val nodes = epub3TocNodes(manifest) { path ->
            assertEquals("OPS/nav/nav.xhtml", path)
            """
                <html xmlns:epub="http://www.idpf.org/2007/ops"><body>
                <nav epub:type="toc"><ol><li><span>Part One</span>
                  <ol><li><a href="../book.xhtml#second%20part">A &amp; B</a></li></ol>
                </li></ol></nav></body></html>
            """.trimIndent()
        }
        val group = nodes.single()
        assertEquals("Part One", group.label)
        assertEquals("OPS/book.xhtml", group.absolutePath)
        assertEquals("second part", group.fragmentId)
        assertEquals("A & B", group.children.single().label)
        assertEquals(group.absolutePath, group.children.single().absolutePath)
    }

    @Test
    fun archiveLookupRetainsCaseAndRejectsPathsOutsideTheBook() {
        assertEquals("OPS/Book.xhtml", safeEpubPathOrNull("OPS/nav/../Book.xhtml"))
        assertEquals(null, safeEpubPathOrNull("/OPS/Book.xhtml"))
        assertEquals(null, safeEpubPathOrNull("OPS/../../book.xhtml"))
        assertEquals("A+B du", "A+B%20du".percentDecodeEpubPath())
    }

    @Test
    fun `scheme resource urls round trip book ids and entry paths`() {
        val bookId = "book id/with spaces&symbols?=#"
        val entryPath = "OEBPS/images/cover (1).png"
        val url = sharedEpubResourceUrl(bookId, entryPath)
        assertTrue(isSharedEpubResourceUrl(url))
        val parsed = parseSharedEpubResourceUrl(url)
        assertEquals(bookId, parsed?.bookId)
        assertEquals(entryPath, parsed?.entryPath)
        val urlWithFragment = sharedEpubResourceUrl(bookId, entryPath) + "#anchor"
        assertEquals(entryPath, parseSharedEpubResourceUrl(urlWithFragment)?.entryPath)
        assertFalse(isSharedEpubResourceUrl("data:image/png;base64,AAA"))
        assertFalse(isSharedEpubResourceUrl("https://example.com/a.png"))
        assertEquals(null, parseSharedEpubResourceUrl("$SharedEpubResourceScheme://r/only-book-id"))
        assertTrue(isSharedEpubSchemeServableResource("x/photo.JPEG"))
        assertFalse(isSharedEpubSchemeServableResource("x/font.woff2"))
        assertFalse(isSharedEpubSchemeServableResource("x/page.xhtml"))
    }
}

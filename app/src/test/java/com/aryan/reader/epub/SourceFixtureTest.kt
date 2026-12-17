package com.aryan.reader.epub

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Minimal publications built in memory. The ZIP contains the original spine, never extracted sections. */
internal data class SourceFixture(
    val bodies: List<String>,
    val nav: List<String> = emptyList(),
    val ncx: List<String> = emptyList(),
    val css: String = "",
) {
    fun epub(image: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun entry(path: String, text: String) {
                val bytes = text.toByteArray()
                val file = ZipEntry(path)
                if (path == "mimetype") {
                    file.method = ZipEntry.STORED
                    file.size = bytes.size.toLong()
                    file.crc = CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(file)
                zip.write(bytes)
                zip.closeEntry()
            }
            entry("mimetype", "application/epub+zip")
            entry("META-INF/container.xml", """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            fun html(body: String) = """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Fixture</title>${if (css.isEmpty()) "" else "<style>$css</style>"}</head><body>$body</body></html>"""
            val manifest = buildString {
                bodies.forEachIndexed { i, body ->
                    append("""<item id="s$i" href="s$i.xhtml" media-type="application/xhtml+xml"/>""")
                    entry("s$i.xhtml", html(body))
                }
                if (image) {
                    append("""<item id="plate" href="plate.png" media-type="image/png"/>""")
                    zip.putNextEntry(ZipEntry("plate.png"))
                    zip.write(java.util.Base64.getDecoder().decode(
                        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="))
                    zip.closeEntry()
                }
                if (nav.isNotEmpty()) {
                    append("""<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""")
                    val rows = nav.mapIndexed { i, path -> """<li><a href="$path">Nav $i</a></li>""" }.joinToString("")
                    entry("nav.xhtml", html("""<nav epub:type="toc"><ol>$rows</ol></nav>"""))
                }
                if (ncx.isNotEmpty()) {
                    append("""<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""")
                    val points = ncx.mapIndexed { i, path ->
                        """<navPoint id="n$i" playOrder="${i + 1}"><navLabel><text>NCX $i</text></navLabel><content src="$path"/></navPoint>"""
                    }.joinToString("")
                    entry("toc.ncx", """<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/"><navMap>$points</navMap></ncx>""")
                }
            }
            val toc = if (ncx.isEmpty()) "" else " toc=\"ncx\""
            val refs = (if (image) """<itemref idref="plate"/>""" else "") + bodies.indices.joinToString("") { """<itemref idref="s$it"/>""" }
            entry("book.opf", """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
                <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">source-test</dc:identifier>
                <dc:title>Fixture</dc:title><dc:language>en</dc:language></metadata>
                <manifest>$manifest</manifest><spine$toc>$refs</spine></package>""")
        }
        return out.toByteArray()
    }
}

internal object SourceFixtures {
    private val headings = (1..3).joinToString("") { """<h1 id="h$it">Heading $it</h1><p>${"Body $it. ".repeat(120)}</p>""" }
    private val two = listOf("<p>Begins here.</p>", "<p>Continues here.</p>")
    val three = SourceFixture(listOf(headings), (1..3).map { "s0.xhtml#h$it" })
    val split = SourceFixture(two, listOf("s0.xhtml"))
    val front = SourceFixture(listOf("<p>Title</p>", "<p>Copyright</p>", "<p>Story</p>"), listOf("s2.xhtml"))
    val inline = SourceFixture(listOf("""<p>Before <span id="inside">after</span></p>"""), listOf("s0.xhtml#inside"))
    const val condition = "@media (max-width: 400px) { p.x { display: none } }"
    const val responsiveBody = """<p>First.</p><p class="x">Wide only.</p><p>Before <span id="inside">after</span>.</p>"""
    val responsive = SourceFixture(listOf(responsiveBody), listOf("s0.xhtml#inside"), css = condition)
    val missing = inline.copy(nav = listOf("s0.xhtml#absent"))
    val reversed = SourceFixture(two, listOf("s1.xhtml", "s0.xhtml"))
    val none = SourceFixture(two)
    val disagree = split.copy(ncx = listOf("s1.xhtml"))
}

class SourceFixtureTest {
    @get:Rule val temp = TemporaryFolder()

    private suspend fun parse(fixture: SourceFixture, legacy: Boolean = false): EpubBook {
        val root = temp.newFolder()
        val context = mockk<Context>()
        every { context.cacheDir } returns root
        return EpubParser(context, legacySections = legacy).createEpubBook(
            fixture.epub().inputStream(), root.name, extractionDirOverride = temp.newFolder()
        )
    }

    @Test fun nativeReaderKeepsOneFileAcrossAllThreeSectionMarkers() = runTest {
        val live = parse(SourceFixtures.three)
        val original = requireNotNull(live.sourceSpine)
        assertEquals(original.files.single().path, live.chapters.single().absPath)
        assertEquals(live.chapters, live.chaptersForPagination)
        assertEquals(original.navigation, live.tableOfContents)
        assertEquals(3, live.tableOfContents.size)
        val book = parse(SourceFixtures.three, legacy = true)
        assertEquals(3, book.chapters.size)
        assertEquals(book.chapters, book.chaptersForPagination)
        assertEquals(book.chapters.map { it.absPath }, book.tableOfContents.map { it.absolutePath })
        assertTrue(book.chapters.all { ".episteme-section-" in it.absPath })
    }

    @Test fun directImageSpineItemHasReadableHtmlEvenAfterMetadataReopen() = runTest {
        val root = temp.newFolder()
        val context = mockk<Context>()
        every { context.cacheDir } returns root
        val parser = EpubParser(context)
        suspend fun open(bytes: ByteArray) = parser.createEpubBook(bytes.inputStream(), "plate",
            sourceFingerprint = "image")
        val cold = open(SourceFixtures.three.epub(image = true))
        val warm = open(byteArrayOf())
        for (book in listOf(cold, warm)) {
            val spine = requireNotNull(book.sourceSpine)
            assertTrue(spine.matches(book.chaptersForPagination))
            val image = spine.files.first()
            assertEquals("plate.png", image.path)
            assertTrue(java.io.File(book.extractionBasePath, image.contentPath).readText().contains("<img"))
        }
    }

    @Test fun originalSpineAndNavigationCardinalitiesCanDifferEitherWay() = runTest {
        assertEquals(2, parse(SourceFixtures.split).chapters.size)
        assertEquals(3, parse(SourceFixtures.front).chapters.size)
        assertEquals("inside", parse(SourceFixtures.inline).tableOfContents.single().fragmentId)
        assertEquals("absent", parse(SourceFixtures.missing).tableOfContents.single().fragmentId)
        assertEquals(listOf("s1.xhtml", "s0.xhtml"), parse(SourceFixtures.reversed).tableOfContents.map { it.absolutePath })
        assertTrue(parse(SourceFixtures.none).tableOfContents.isEmpty())
        assertEquals("Nav 0", parse(SourceFixtures.disagree).tableOfContents.single().label)
    }
}

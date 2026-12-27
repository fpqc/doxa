package io.github.fpqc.doxa.paginatedreader

import android.graphics.Typeface
import androidx.compose.ui.unit.Constraints
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Test

class Woff2ConverterTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun withBook(check: (File, List<FontFaceInfo>) -> Unit) {
        val root = Files.createTempDirectory(instrumentation.targetContext.cacheDir.toPath(), "woff2").toFile()
        try {
            val book = File(root, "book").apply { mkdir() }
            ZipInputStream(instrumentation.context.assets.open("epub/cormorant-woff2.epub")).use { zip ->
                while (true) {
                    val name = zip.nextEntry?.name ?: break
                    if (name == "font.woff2" || name == "style.css") {
                        File(book, name).outputStream().use { zip.copyTo(it) }
                    }
                }
            }
            val faces = CssParser.parseFontFaces(
                cssContent = File(book, "style.css").readText(), cssPath = "style.css",
                constraints = Constraints(maxWidth = 400, maxHeight = 800),
                isDarkTheme = false, adaptThemeColors = false,
            )
            assertEquals("font.woff2", faces.single().src)
            check(book, faces)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun embeddedFaceLoadsColdAndFromCache() = withBook { book, faces ->
        val source = File(book, "font.woff2")
        val bytes = source.readBytes()
        assertEquals(setOf("cormorant sc"), loadFontFamilies(faces, book.path).keys)
        val cached = File(book.parentFile, "font_cache").listFiles()!!.single()
        assertEquals(600, Typeface.createFromFile(cached).weight)
        assertArrayEquals(Woff2Converter.convertWoff2ToTtf(bytes), cached.readBytes())
        assertEquals(setOf("cormorant sc"), loadFontFamilies(faces, book.path).keys)
        assertArrayEquals(bytes, source.readBytes())
    }

    @Test fun badFaceFallsBackWithoutCachingOrPoisoningNextLoad() = withBook { book, faces ->
        val source = File(book, "font.woff2")
        val bytes = source.readBytes()
        source.writeBytes(bytes.copyOf(24))
        assertNull(Woff2Converter.convertWoff2ToTtf(byteArrayOf()))
        assertNull(Woff2Converter.convertWoff2ToTtf(source.readBytes()))
        assertTrue(loadFontFamilies(faces, book.path).isEmpty())
        assertTrue(File(book.parentFile, "font_cache").listFiles().orEmpty().isEmpty())
        source.writeBytes(bytes)
        assertEquals(setOf("cormorant sc"), loadFontFamilies(faces, book.path).keys)
    }
}

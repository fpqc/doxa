package io.github.fpqc.doxa.data

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TransferredAppearanceTest {
    @get:Rule val temp = TemporaryFolder()
    private val files by lazy { temp.newFolder("io.example.reader", "files") }
    private val oldFiles = "/data/user/11/io.example.reader/files"
    private val oldFont = "$oldFiles/custom_fonts/Book.ttf"
    private val font = CustomFontEntity("id", "Family", "Book.ttf", "ttf", oldFont, 100L)

    @Test fun fontCatalogAndSelectionResolveTogetherWhenTheFileArrives() {
        assertEquals(font, files.transferredFont(font))
        assertEquals("custom|$oldFont", files.transferredTypeface("custom|$oldFont"))
        val target = File(files, "custom_fonts/Book.ttf")
        target.parentFile!!.mkdirs()
        target.writeText("original")
        val restored = files.transferredFont(font)
        assertEquals(font.copy(path = target.path), restored)
        assertEquals(restored, files.transferredFont(restored))
        assertEquals("custom|${target.path}", files.transferredTypeface("custom|$oldFont"))
        assertEquals("original", target.readText())
        val deleted = font.copy(isDeleted = true)
        assertEquals(deleted, files.transferredFont(deleted))
        val inconsistent = font.copy(fileName = "Other.otf")
        assertEquals(inconsistent, files.transferredFont(inconsistent))
    }

    @Test fun textureFromPrimaryProfileAlsoResolves() {
        val target = File(files, "reader_textures/Paper.webp")
        target.parentFile!!.mkdirs()
        target.writeText("paper")
        val value = "file:/data/data/io.example.reader/files/reader_textures/Paper.webp"
        assertEquals("file:${target.path}", files.transferredTexture(value))
        assertEquals("paper", files.transferredTexture("paper"))
    }

    @Test fun rejectsUnrelatedPathsAndLinkedFiles() {
        val target = File(files, "custom_fonts/Book.ttf")
        target.parentFile!!.mkdirs()
        target.writeText("font")
        for (value in listOf(
            "custom|/sdcard/Book.ttf",
            "custom|$oldFiles/custom_fonts/nested/Book.ttf",
            "custom|$oldFiles/custom_fonts/../Book.ttf",
            "custom|/data/user/11/other.package/files/custom_fonts/Book.ttf",
            "original",
        )) assertEquals(value, files.transferredTypeface(value))
        Files.createSymbolicLink(File(target.parentFile, "Alias.ttf").toPath(), target.toPath())
        val alias = "custom|$oldFiles/custom_fonts/Alias.ttf"
        assertEquals(alias, files.transferredTypeface(alias))
    }
}

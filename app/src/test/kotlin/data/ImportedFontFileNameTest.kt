package io.github.fpqc.doxa.data

import org.junit.Assert.assertEquals
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Test

class ImportedFontFileNameTest {
    @Test
    fun importedFontFileNamePreservesVariableFontVariantTokens() {
        val fileName = importedFontFileName(
            displayName = "Pliant-Italic-VariableFont_wdth,wght",
            extension = "TTF"
        )

        assertEquals("Pliant-Italic-VariableFont_wdth,wght.ttf", fileName)
    }

    @Test
    fun importedFontFileNameRemovesPathUnsafeCharacters() {
        val fileName = importedFontFileName(
            displayName = """Pliant/Italic:VariableFont*wdth?wght""",
            extension = "t/tf"
        )

        assertEquals("Pliant_Italic_VariableFont_wdth_wght.ttf", fileName)
    }

    @Test
    fun importedFontFileNameFallsBackForBlankNames() {
        assertTrue(importedFontFileName("...", "ttf").startsWith("font."))
    }

    @get:Rule val temp = TemporaryFolder()

    @Test fun longNameCollisionsNeverReplaceAnImportedFont() {
        val name = "A".repeat(130)
        fun save(id: String) = copyImportedFont(temp.root, name, "ttf", id, id.byteInputStream())
        val first = save("11111111")
        val second = save("22222222")
        assertThrows(IOException::class.java) { save("22222222-collision") }
        assertEquals("11111111", first.readText())
        assertEquals("22222222", second.readText())
        assertEquals(120, second.nameWithoutExtension.length)
    }

    @Test fun failedProviderReadDoesNotRegisterOrLeaveAPartialFont() {
        fun save(source: InputStream?) = copyImportedFont(temp.root, "Family", "ttf", "33333333", source)
        assertThrows(IOException::class.java) { save(null) }
        assertThrows(IOException::class.java) { save("".byteInputStream()) }
        val original = save("complete".byteInputStream())
        val broken = object : InputStream() {
            var remaining = 9000
            override fun read(): Int = if (remaining-- > 0) 42 else throw IOException("read failed")
        }
        assertThrows(IOException::class.java) { save(broken) }
        assertEquals(listOf(original), temp.root.listFiles()!!.toList())
        assertEquals("complete", original.readText())
    }
}

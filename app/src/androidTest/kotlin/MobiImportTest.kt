package io.github.fpqc.doxa

import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.epub.MobiParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class MobiImportTest {
    @Test
    fun huffDic() = checkSample("sample-unicode-huffdic.mobi", "Libmobi")

    @Test
    fun uncompressed() = checkSample("sample-unicode-uncompressed.mobi", "Libmobi test sample")

    private fun checkSample(name: String, expectedTitle: String) = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "mobi-test").toFile()
        try {
            val book = instrumentation.context.assets.open(name).use {
                requireNotNull(MobiParser(context).createMobiBook(it, name, name, extractionDirOverride = dir))
            }
            assertEquals(expectedTitle, book.title)
            assertTrue(book.chapters.sumOf { it.plainTextContent.length } > 100)
        } finally {
            dir.deleteRecursively()
        }
    }
}

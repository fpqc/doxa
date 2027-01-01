package io.github.fpqc.doxa.pdf

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfReleaseRulesTest {

    @Test
    fun `release rules keep pdf reader and pdfium internals`() {
        val rules = readProguardRules()

        for (facade in listOf("PdfViewerScreenKt", "PdfViewerOverlaysKt", "PdfPageComposableKt")) {
            val prefix = "-keep class io.github.fpqc.doxa.pdf.$facade"
            assertTrue("$facade must be kept", "$prefix { *; }" in rules.lines())
            assertTrue("$facade generated classes must be kept", "$prefix\$* { *; }" in rules.lines())
        }
        assertTrue(rules.contains("-keep class io.legere.pdfiumandroid.**"))
        assertTrue(rules.contains("-keep class io.github.fpqc.doxa.pdf.NativePdfiumBridge"))
    }

    @Test
    fun `native pdfium bridge loads lazily`() {
        val source = readSourceFile("src/main/kotlin/pdf/NativePdfiumBridge.kt")

        assertTrue(source.contains("fun ensureLoaded(): Boolean"))
        assertTrue(!source.contains("init {\n        System.loadLibrary"))
    }

    private fun readProguardRules(): String = readSourceFile("proguard-rules.pro")

    private fun readSourceFile(path: String): String {
        val candidates = listOf(
            File(path),
            File("app", path)
        )
        val file = candidates.firstOrNull { it.isFile }
        requireNotNull(file) { "Unable to locate $path" }
        return file.readText()
    }
}

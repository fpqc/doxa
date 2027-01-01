package io.github.fpqc.doxa.pdf

import android.app.Application
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class PdfExportCleanupTest {
    @Test fun providerCloseFailureStillReleasesOnlyThisExportsPrivateCopies() {
        val context = RuntimeEnvironment.getApplication()
        val directory = File(context.cacheDir, "pdfium_annotation_export").apply { mkdirs() }
        val other = File.createTempFile("other_", ".pdf", directory).apply { writeText("unrelated") }
        val before = directory.listFiles().orEmpty().toSet()
        val output = object : ByteArrayOutputStream() {
            override fun close() { throw IOException("provider close failed") }
        }
        try {
            val failure = assertThrows(IOException::class.java) {
                runBlocking {
                    PdfiumAnnotationExporter.exportAnnotatedPdf(context, Uri.fromFile(other), output, null, emptyMap())
                }
            }
            assertEquals("provider close failed", failure.message)
            assertEquals("unrelated", output.toString())
            assertEquals(before, directory.listFiles().orEmpty().toSet())
        } finally {
            other.delete()
        }
    }
}

package io.github.fpqc.doxa.epub

import android.net.Uri
import io.github.fpqc.doxa.BookImporter
import io.github.fpqc.doxa.data.AndroidBookArtifactStore
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class CalibreBundleIdentityTest {
    @Test fun reimportNeverReusesAnEarlierExternalRemovalTarget() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val importer = BookImporter(context)
        val artifacts = mockk<AndroidBookArtifactStore>()
        val archive = File.createTempFile("calibre", ".zip", context.cacheDir)
        val copies = mutableListOf<File>()
        try {
            ZipOutputStream(archive.outputStream()).use {
                it.putNextEntry(ZipEntry("metadata.opf"))
                it.write("<package><metadata/></package>".toByteArray())
                it.closeEntry()
                it.putNextEntry(ZipEntry("book.epub"))
                it.write("same bytes".toByteArray())
                it.closeEntry()
            }
            repeat(2) {
                val result = requireNotNull(CalibreBundleExtractor.processZip(
                    context, Uri.fromFile(archive), "same-id", importer, artifacts,
                ))
                copies += File(requireNotNull(result.internalBookUri.path))
            }
            assertNotEquals(copies[0], copies[1])
            assertEquals("same bytes", copies[0].readText())
            assertEquals("same bytes", copies[1].readText())
        } finally {
            copies.forEach { it.delete() }
            archive.delete()
        }
    }
}

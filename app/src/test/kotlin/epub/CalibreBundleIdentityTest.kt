package io.github.fpqc.doxa.epub

import android.graphics.Bitmap
import android.net.Uri
import io.github.fpqc.doxa.BookImporter
import io.github.fpqc.doxa.data.AndroidBookArtifactStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
            writeBundle(archive)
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

    @Test fun failedCoverWriteLeavesNeitherStagedNorUnregisteredBook() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val importer = BookImporter(context)
        val artifacts = mockk<AndroidBookArtifactStore>()
        coEvery { artifacts.saveCoverToCache(any(), any(), any()) } throws java.io.IOException("cover unavailable")
        val archive = File.createTempFile("calibre", ".zip", context.cacheDir)
        val id = archive.nameWithoutExtension
        try {
            writeBundle(archive, withCover = true)
            assertNull(CalibreBundleExtractor.processZip(context, Uri.fromFile(archive), id, importer, artifacts))
            coVerify(exactly = 1) { artifacts.saveCoverToCache(any(), any(), any()) }
            assertEquals(0, File(context.filesDir, "books").listFiles()!!.count { it.name.startsWith("$id-") })
            assertEquals(0, context.cacheDir.listFiles()!!.count { it.name.startsWith("temp_bundle_$id-") })
        } finally {
            archive.delete()
        }
    }

    private fun writeBundle(archive: File, withCover: Boolean = false) {
        ZipOutputStream(archive.outputStream()).use {
            it.putNextEntry(ZipEntry("metadata.opf"))
            it.write("<package><metadata/></package>".toByteArray())
            it.closeEntry()
            it.putNextEntry(ZipEntry("book.epub"))
            it.write("same bytes".toByteArray())
            it.closeEntry()
            if (withCover) {
                it.putNextEntry(ZipEntry("cover.jpg"))
                Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
                it.closeEntry()
            }
        }
    }
}

package io.github.fpqc.doxa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class MainViewModelCacheSweepTargetsTest {
    @get:Rule val folder = TemporaryFolder()

    private fun targets(vararg names: String) = CacheSweepTargets(names.map(::File).toTypedArray())

    @Test
    fun `cache without library entries needs no indexes`() {
        val sweepTargets = targets("temp_import_1", "sync_bundle_2", "covers", "extracted_epubs")

        assertFalse(sweepTargets.needsActiveBookDirs)
        assertFalse(sweepTargets.needsStreamHashes)
        assertFalse(sweepTargets.needsLibraryIds)
    }

    @Test
    fun `active book dir needs the library ids`() {
        val sweepTargets = targets("temp_import_1", "imported_file_book-1_deadbeef")

        assertTrue(sweepTargets.needsActiveBookDirs)
        assertFalse(sweepTargets.needsStreamHashes)
        assertTrue(sweepTargets.needsLibraryIds)
    }

    @Test
    fun `opds stream dir needs the library ids`() {
        val sweepTargets = targets("opds_stream_-12345")

        assertFalse(sweepTargets.needsActiveBookDirs)
        assertTrue(sweepTargets.needsStreamHashes)
        assertTrue(sweepTargets.needsLibraryIds)
    }

    @Test
    fun `temporary book dir is not an active book dir`() {
        val sweepTargets = targets("imported_file_tmp_import_1")

        assertFalse(sweepTargets.needsActiveBookDirs)
        assertFalse(sweepTargets.needsStreamHashes)
    }

    @Test
    fun `both kinds are detected in one pass`() {
        val sweepTargets = targets("imported_file_book-1_deadbeef", "opds_stream_-12345")

        assertTrue(sweepTargets.needsActiveBookDirs)
        assertTrue(sweepTargets.needsStreamHashes)
        assertTrue(sweepTargets.needsLibraryIds)
    }

    @Test
    fun `empty cache needs no indexes`() {
        assertFalse(targets().needsLibraryIds)
    }

    @Test
    fun `sweep keeps legacy and current book paths and exact signed stream hashes`() {
        val id = "a long book id"
        val active = folder.newFolder(io.github.fpqc.doxa.epub.ImportedFileCache.activeBookDirName(id))
        val legacy = folder.newFolder("imported_file_$id")
        val stream = folder.newFolder("opds_stream_${id.hashCode()}")
        val unrelated = folder.newFolder("other")
        val old = folder.newFolder("imported_file_unknown")
        val missing = folder.newFolder("opds_stream_0")
        val snapshot = folder.root.listFiles()!!
        val afterSnapshot = folder.newFolder("opds_stream_1")
        CacheSweepTargets(snapshot).prune(setOf(id), Long.MAX_VALUE)
        listOf(active, legacy, stream, unrelated, afterSnapshot).forEach { assertTrue(it.exists()) }
        assertFalse(old.exists())
        assertFalse(missing.exists())
    }

    @Test
    fun `both book and scratch deletion require strictly older than cutoff but streams do not`() {
        val temp = folder.newFile("temp_file")
        val sync = folder.newFolder("sync_bundle_old")
        val book = folder.newFolder("imported_file_recent")
        val stream = folder.newFolder("opds_stream_123")
        val cutoff = listOf(temp, sync, book, stream).minOf { it.lastModified() }
        CacheSweepTargets(folder.root.listFiles()!!).prune(emptySet(), cutoff)
        assertTrue(temp.exists())
        assertTrue(sync.exists())
        assertTrue(book.exists())
        assertFalse(stream.exists())
        CacheSweepTargets(folder.root.listFiles()!!).prune(emptySet(), Long.MAX_VALUE)
        assertEquals(0, folder.root.listFiles()!!.size)
    }
}

package io.github.fpqc.doxa.opds

import android.net.Uri
import androidx.room.Room
import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.toRecentFileEntity
import io.github.fpqc.doxa.shared.opds.OpdsStreamReference
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.IOException
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class OpdsStreamVaultTest {
    private class Fake : OpdsCryptor {
        private val data = mutableMapOf<Pair<String,String>,String>()
        var reject = false
        var corrupt = false
        override fun seal(plaintext: String, aad: String): String {
            check(!reject)
            return UUID.randomUUID().toString().also { data[it to aad] = plaintext }
        }
        override fun open(envelope: String, aad: String): String =
            if (corrupt) "corrupt" else data.getValue(envelope to aad)
    }

    private val context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context,AppDatabase::class.java).allowMainThreadQueries().build()
    private val dao = db.recentFileDao()
    private val cipher = Fake()
    private val vault = OpdsStreamVault(context,cipher)
    private val stream = OpdsStreamReference("book/&+",8,"https://fixture.invalid/p/{page}?sig=sample%2Btoken&x=1","cat+")
    private fun legacy(id:String) = "opds-pse://stream?id="+Uri.encode(id)+"&count=8&url="+
        Uri.encode(stream.urlTemplate)+"&catalogId="+Uri.encode(stream.catalogId)
    private fun row(id:String, uri:String) = RecentFileItem(id,uri,FileType.CBZ,"Comic",123L,
        lastPage=4,progressPercentage=50f,bookmarksJson="[]",customName="Mine").toRecentFileEntity()
    @After fun close() = db.close()

    @Test fun upgradePreservesIdentityProgressAndRetiredRows() = runTest {
        val book = row(stream.id,legacy(stream.id))
        val removed = row("removed",legacy("removed")).copy(isDeleted=true)
        val local = row("local","file:///comic.cbz")
        dao.insertOrUpdateFiles(listOf(book,removed,local))
        assertTrue(vault.migrate(dao))
        for (before in listOf(book,removed)) {
            val after = requireNotNull(dao.getFileByBookId(before.bookId))
            assertEquals(before.copy(uriString=after.uriString),after)
            val opaque = Uri.parse(requireNotNull(after.uriString))
            assertNull(opaque.getQueryParameter("url"))
            assertFalse(opaque.toString().contains("sample"))
            assertEquals(stream.copy(id=before.bookId),OpdsStreamVault(context,cipher).resolve(opaque))
            val payload = File(context.noBackupFilesDir,"opds-stream-v1/"+opaque.getQueryParameter("ref"))
            assertFalse(payload.readText().contains("sample"))
        }
        assertEquals(local,dao.getFileByBookId(local.bookId))
        assertTrue(dao.legacyStreams().isEmpty())
        cipher.reject = true
        assertTrue(vault.migrate(dao))
    }

    @Test fun failedEncryptionOrReadBackNeverReplacesTheOriginal() = runTest {
        val book = row(stream.id,legacy(stream.id))
        dao.insertOrUpdateFile(book)
        cipher.reject = true
        assertFalse(vault.migrate(dao))
        assertEquals(book,dao.getFileByBookId(stream.id))
        cipher.reject = false
        cipher.corrupt = true
        assertFalse(vault.migrate(dao))
        assertEquals(book,dao.getFileByBookId(stream.id))
        cipher.corrupt = false
        assertTrue(vault.migrate(dao))
    }

    @Test fun freshTapRebindsTheSameCatalogOnlyAndStaleRepairCannotOverwriteIt() = runTest {
        val first = vault.fromCatalog(dao,stream)
        val book = row(stream.id,first.toString())
        dao.insertOrUpdateFile(book)
        assertEquals(first,vault.fromCatalog(dao,stream))
        val swapped = Uri.parse(first.toString().replace("count=8","count=9"))
        assertThrows(IOException::class.java) { vault.resolve(swapped) }
        val restore = OpdsStreamVault(context,Fake())
        val error = assertThrows(IOException::class.java) { restore.resolve(first) }
        assertFalse(error.message.orEmpty().contains("sample"))
        assertNull(error.cause)
        assertTrue(runCatching { restore.fromCatalog(dao,stream.copy(catalogId="other")) }.isFailure)
        assertEquals(book,dao.getFileByBookId(stream.id))
        val fresh = stream.copy(urlTemplate="https://fixture.invalid/p/{page}?sig=new")
        val renewed = restore.fromCatalog(dao,fresh)
        assertEquals(renewed,restore.upgrade(dao,stream.id,Uri.parse(legacy(stream.id))))
        assertEquals(fresh,restore.resolve(renewed))
        assertEquals(book.copy(uriString=renewed.toString()),dao.getFileByBookId(stream.id))
    }

    @Test fun unrelatedFileWithMatchingBookIdIsUntouched() = runTest {
        val book = row(stream.id,"file:///comic.cbz")
        dao.insertOrUpdateFile(book)
        assertTrue(runCatching { vault.fromCatalog(dao,stream) }.isFailure)
        assertTrue(runCatching { vault.upgrade(dao,stream.id,Uri.parse(legacy(stream.id))) }.isFailure)
        assertEquals(book,dao.getFileByBookId(stream.id))
    }
}

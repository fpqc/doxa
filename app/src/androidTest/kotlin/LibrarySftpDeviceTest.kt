package io.github.fpqc.doxa

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.RecentFilesRepository
import io.github.fpqc.doxa.cloudlibrary.hexDigest
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Opt-in USB test. Each client has a private Room catalog, preference file and books directory. */
class LibrarySftpDeviceTest {
    @Test fun uploadThenDownloadOnFreshClient() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.containsKey("sftpPort"))
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(app.cacheDir, "sftp-test-" + UUID.randomUUID())
        check(root.mkdir())
        val seed = File(app.cacheDir, "usb-sftp.epub")
        val secret = File(app.cacheDir, "usb-sftp.password").readText()
        val fingerprint = requireNotNull(args.getString("sftpFingerprint"))
        val removal = args.getString("disposableCloud") == "true"
        if (removal) check(app.packageName == "io.github.fpqc.doxa.libre.tapbench.debug")
        val endpoint = SftpDestination("127.0.0.1", args.getString("sftpPort")!!.toInt(),
            if (removal) "doxa-tan" else "reader", if (removal) "/test" else "/")
        val id = MessageDigest.getInstance("SHA-256").digest(seed.readBytes()).hexDigest()
        assertEquals(args.getString("sftpDigest"), id)

        suspend fun LibrarySftp.perform(action: () -> Unit) = withContext(Dispatchers.Main) {
            action()
            withTimeout(90000) { while (busy) delay(25) }
            assertNull(message)
        }

        suspend fun client(name: String, block: suspend (LibrarySftp, RecentFilesRepository) -> Unit) {
            val dir = File(root, name).also { check(it.mkdir()) }
            val context = object : ContextWrapper(app) {
                override fun getFilesDir() = dir
                override fun getSharedPreferences(key: String, mode: Int) =
                    app.getSharedPreferences(root.name + name + key, mode)
            }
            val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            try {
                val store = RecentFilesRepository(context, db)
                val sync = LibrarySftp(context, store, scope) { error("Arrow opened the book") }
                var offered: String? = null
                sync.perform { sync.connect(endpoint, "") { offered = it } }
                assertEquals(fingerprint, offered)
                sync.perform { sync.connect(endpoint.copy(fingerprint = offered), secret) { fail() } }
                assertTrue(sync.connected)
                block(sync, store)
            } finally {
                scope.coroutineContext.job.cancelAndJoin()
                db.close()
                app.deleteSharedPreferences(root.name + name + "sftp_library_v1")
            }
        }

        try {
            runBlocking {
                client("upload") { sync, store ->
                    if (removal) check(sync.catalog.value.books.isEmpty())
                    val row = RecentFileItem(id, Uri.fromFile(seed).toString(), FileType.EPUB,
                        "USB transfer.epub", 1L, title = "USB transfer", author = "Doxa test", fileSize = seed.length())
                    store.addRecentFile(row)
                    val stored = requireNotNull(store.getFileByBookId(id))
                    sync.perform { sync.request(listOf(stored)) }
                    assertTrue(id in sync.catalog.value.downloadedIds())
                    assertEquals(seed.length(), sync.catalog.value.books.getValue(id).size)
                }
                client("download") { sync, store ->
                    val online = sync.catalog.value.merge(emptyList()).single { it.bookId == id }
                    assertFalse(online.isAvailable)
                    assertNull(store.getFileByBookId(id))
                    assertEquals("USB transfer", online.title)
                    sync.perform { sync.request(listOf(online)) }
                    val saved = requireNotNull(store.getFileByBookId(id))
                    assertTrue(saved.isAvailable)
                    assertTrue(id in sync.catalog.value.downloadedIds())
                    val file = File(requireNotNull(saved.getUri()?.path))
                    assertTrue(file.canonicalFile.startsWith(root.canonicalFile))
                    assertArrayEquals(seed.readBytes(), file.readBytes())
                    assertEquals(id, MessageDigest.getInstance("SHA-256").digest(file.readBytes()).hexDigest())
                    assertTrue(file.parentFile!!.listFiles()!!.none { it.name.endsWith(".part") })
                    if (!removal) return@client
                    store.updateCustomName(id, "Kept across downloads")
                    sync.perform { sync.remove(listOf(saved), permanent = false) }
                    assertFalse(file.exists())
                    val detached = requireNotNull(store.getFileByBookId(id))
                    assertFalse(detached.isAvailable)
                    assertNull(detached.uriString)
                    sync.perform { sync.request(listOf(detached)) }
                    val restored = requireNotNull(store.getFileByBookId(id))
                    assertEquals("Kept across downloads", restored.customName)
                    val again = File(requireNotNull(restored.getUri()?.path))
                    assertArrayEquals(seed.readBytes(), again.readBytes())
                    sync.perform { sync.remove(listOf(restored), permanent = true) }
                    assertFalse(again.exists())
                    assertNull(store.getFileByBookId(id))
                    sync.perform { sync.refresh() }
                    assertFalse(id in sync.catalog.value.books)
                }
            }
        } finally {
            root.deleteRecursively()
        }
    }
}

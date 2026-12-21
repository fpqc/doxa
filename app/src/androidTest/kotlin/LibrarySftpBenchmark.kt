package io.github.fpqc.doxa

import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.os.SystemClock.elapsedRealtime
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFilesRepository
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.sync.hexDigest
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Opt-in batch download. The fixture manifest is supplied by the USB test harness. */
class LibrarySftpBenchmark {
    @Test fun downloadBatch() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.containsKey("sftpBatchPort"))
        val runner = InstrumentationRegistry.getInstrumentation()
        val app = runner.targetContext
        val expected = File(app.cacheDir, "usb-sftp.ids").readLines()
        val folder = args.getString("catalogFixture") ?: ""
        require(folder in setOf("", "batch", "full", "scale"))
        val count = args.getString("catalogCount")?.toInt() ?: 500
        require(count in 500..20000 && expected.size == count && expected.toSet().size == count)
        val secret = File(app.cacheDir, "usb-sftp.password").readText()
        val target = SftpDestination("127.0.0.1", args.getString("sftpBatchPort")!!.toInt(), "reader", "/$folder",
            requireNotNull(args.getString("sftpFingerprint")))
        val root = File(app.cacheDir, "sftp-batch-" + UUID.randomUUID())
        check(root.mkdir())
        val context = object : ContextWrapper(app) {
            override fun getFilesDir() = root
            override fun getSharedPreferences(key: String, mode: Int) = app.getSharedPreferences(root.name + key, mode)
        }
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val store = RecentFilesRepository(context, db)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val sync = LibrarySftp(context, store, scope) { error("Batch unexpectedly opened a book") }
        fun report(text: String) {
            runner.sendStatus(2, Bundle().apply { putString("stream", "\n$text\n") })
        }
        suspend fun measure(action: () -> Unit) = withContext(Dispatchers.Main) {
            val start = elapsedRealtime()
            action()
            withTimeout(3_500_000L) { while (sync.busy) delay(25) }
            val duration = elapsedRealtime() - start
            sync.failure?.let { throw AssertionError("Verified ${sync.catalog.value.verified.size} books", it) }
            assertNull(sync.message)
            duration
        }
        runBlocking {
            try {
                val catalogMs = measure { sync.connect(target, secret) { fail("Untrusted server") } }
                assertTrue(sync.connected)
                val rows = sync.catalog.value.merge(emptyList()).associateBy { it.bookId }
                assertEquals(expected.toSet(), rows.keys)
                val batch = expected.map { rows.getValue(it) }
                assertTrue(batch.all { !it.isAvailable })
                report("catalogMs=$catalogMs books=${rows.size}")
                if (folder == "full" || folder == "scale") {
                    val refreshMs = measure { sync.refresh() }
                    assertEquals(rows.keys, sync.catalog.value.books.keys)
                    assertTrue(sync.catalog.value.verified.isEmpty())
                    assertTrue(root.walkTopDown().none { it.isFile })
                    assertTrue(store.getAllFilesForSync().isEmpty())
                    report("refreshMs=$refreshMs verified=$count")
                    return@runBlocking
                }
                val transferMs = measure { sync.request(batch) }
                assertEquals(rows.keys, sync.catalog.value.syncedIds())
                var bytes = 0L
                for (id in expected) {
                    val saved = requireNotNull(store.getFileByBookId(id))
                    assertTrue(saved.isAvailable)
                    val file = File(requireNotNull(saved.getUri()?.path))
                    check(file.canonicalFile.startsWith(root.canonicalFile))
                    val hash = MessageDigest.getInstance("SHA-256")
                    file.inputStream().use {
                        val buffer = ByteArray(65536)
                        while (true) {
                            val n = it.read(buffer)
                            if (n < 0) break
                            hash.update(buffer, 0, n)
                            bytes += n
                        }
                    }
                    assertEquals(id, hash.digest().hexDigest())
                }
                assertEquals(500, root.resolve("books").listFiles()!!.size)
                report("transferMs=$transferMs bytes=$bytes verified=${expected.size}")
            } finally {
                scope.coroutineContext.job.cancelAndJoin()
                db.close()
                app.deleteSharedPreferences(root.name + "sftp_library_v1")
                check(root.deleteRecursively())
            }
        }
    }
}

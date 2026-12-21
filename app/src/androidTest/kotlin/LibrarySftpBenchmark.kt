package io.github.fpqc.doxa

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Build
import android.os.PowerManager
import android.os.Bundle
import java.util.concurrent.atomic.AtomicLong
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import android.os.SystemClock.elapsedRealtime
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFilesRepository
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.cloudlibrary.hexDigest
import io.github.fpqc.doxa.cloudlibrary.BulkDownload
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
        val catalogNanos = AtomicLong()
        val commitNanos = AtomicLong()
        val writes = AtomicLong()
        val dbNanos = AtomicLong()
        val power = app.getSystemService(PowerManager::class.java)
        var thermalPeak = -1
        val context = object : ContextWrapper(app) {
            override fun getFilesDir() = root
            override fun getSharedPreferences(key: String, mode: Int): SharedPreferences {
                val prefs = app.getSharedPreferences(root.name + key, mode)
                if (key != "sftp_library_v1") return prefs
                return object : SharedPreferences by prefs {
                    override fun edit(): SharedPreferences.Editor {
                        val start = System.nanoTime()
                        val editor = prefs.edit()
                        return object : SharedPreferences.Editor by editor {
                            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                                editor.putString(key, value)
                                return this
                            }
                            override fun commit(): Boolean {
                                val before = System.nanoTime()
                                val result = editor.commit()
                                val end = System.nanoTime()
                                commitNanos.addAndGet(end - before)
                                catalogNanos.addAndGet(end - start)
                                writes.incrementAndGet()
                                return result
                            }
                        }
                    }
                }
            }
        }
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val store = RecentFilesRepository(context, db)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val timedStore = object : AndroidBookStore by store {
            override suspend fun insertDownloads(items: List<RecentFileItem>): Set<String> {
                val start = System.nanoTime()
                return store.insertDownloads(items).also { dbNanos.addAndGet(System.nanoTime() - start) }
            }
            override suspend fun addRecentFile(item: RecentFileItem) {
                val start = System.nanoTime()
                store.addRecentFile(item)
                dbNanos.addAndGet(System.nanoTime() - start)
            }
            override suspend fun getFileByBookId(bookId: String): RecentFileItem? {
                val start = System.nanoTime()
                return store.getFileByBookId(bookId).also { dbNanos.addAndGet(System.nanoTime() - start) }
            }
        }
        val sync = LibrarySftp(context, timedStore, scope) { error("Batch unexpectedly opened a book") }
        fun report(text: String) {
            runner.sendStatus(2, Bundle().apply { putString("stream", "\n$text\n") })
        }
        suspend fun measure(action: () -> Unit) = withContext(Dispatchers.Main) {
            val start = elapsedRealtime()
            action()
            withTimeout(3_500_000L) {
                var lastProgress = start
                var verified = 0
                var sampleAt = start
                while (sync.busy) {
                    if (Build.VERSION.SDK_INT >= 29 && elapsedRealtime() >= sampleAt) {
                        thermalPeak = maxOf(thermalPeak, power.currentThermalStatus)
                        val now = elapsedRealtime()
                        val countSaved = sync.catalog.value.verified.size
                        if (countSaved != verified) {
                            lastProgress = now
                            verified = countSaved
                        }
                        if (now - lastProgress >= 8000 && sync.progress.isNotEmpty()) {
                            lastProgress = now
                            val uid = android.os.Process.myUid()
                            report("stall at $verified rx=${android.net.TrafficStats.getUidRxBytes(uid)} " +
                                "tx=${android.net.TrafficStats.getUidTxBytes(uid)}")
                            for ((thread, frames) in Thread.getAllStackTraces()) {
                                if (frames.any { it.className.startsWith("com.jcraft.jsch.") ||
                                        it.className.startsWith("io.github.fpqc.doxa.cloudlibrary.") }) {
                                    report("${thread.state} " + frames.take(14).joinToString(" "))
                                }
                            }
                        }
                        sampleAt = now + 1000
                    }
                    delay(25)
                }
            }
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
                val mode = BulkDownload.valueOf(args.getString("transferMode") ?: "SFTP")
                if (mode != BulkDownload.SFTP) measure { sync.bulkDownload(mode) }
                catalogNanos.set(0)
                commitNanos.set(0)
                dbNanos.set(0)
                writes.set(0)
                thermalPeak = -1
                val transferMs = measure { sync.request(batch) }
                report("thermalPeak=$thermalPeak saves=${writes.get()} catalogSaveMs=${catalogNanos.get()/1000000} " +
                    "commitMs=${commitNanos.get()/1000000} dbMs=${dbNanos.get()/1000000}")
                assertEquals(((count + DOWNLOAD_BATCH_SIZE - 1) / DOWNLOAD_BATCH_SIZE).toLong(), writes.get())
                assertEquals(mode != BulkDownload.SFTP, sync.usedArchive)
                report("mode=$mode")
                assertEquals(rows.keys, sync.catalog.value.downloadedIds())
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
                // Outside the timed interval, simulate a competing import and a fresh row together.
                val existing = requireNotNull(store.getFileByBookId(expected.first()))
                val fresh = existing.copy(bookId = "fresh")
                assertEquals(setOf("fresh"), store.insertDownloads(listOf(existing.copy(title = "collision"), fresh)))
                assertEquals(existing.title, store.getFileByBookId(existing.bookId)?.title)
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

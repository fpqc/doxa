package io.github.fpqc.doxa

import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.PixelCopy
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.cloudlibrary.hexDigest
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Fresh disposable debug installation data per sample. No cached page or local book. */
class LibraryTapBenchmark {

    /** Seed real book files only in the isolated, explicitly requested recording app. */
    @Test fun seedCloudDemo() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("seedCloudDemo") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        check(app.packageName == "io.github.fpqc.doxa.libre.tapbench.debug")
        val store = AndroidAppGraph(app).bookStore
        kotlinx.coroutines.runBlocking {
            check(store.getAllFilesForSync().isEmpty())
            for (index in 1..3) {
                val seed = File(app.cacheDir, "demo$index.epub")
                val id = MessageDigest.getInstance("SHA-256").digest(seed.readBytes()).hexDigest()
                val book = BookImporter(app).createBookFile("$id.epub")
                seed.copyTo(book)
                val (title, author) = File(app.cacheDir, "demo$index.txt").readLines()
                val cover = File(app.cacheDir, "demo$index.jpg")
                store.addRecentFile(io.github.fpqc.doxa.data.RecentFileItem(
                    id, android.net.Uri.fromFile(book).toString(), FileType.EPUB, "$title.epub",
                    System.currentTimeMillis(), title = title, author = author, fileSize = book.length(),
                    coverImagePath = cover.takeIf { it.isFile }?.absolutePath, isRecent = true,
                ))
            }
            check(store.getAllFilesForSync().size == 3)
        }
    }

    @Test fun tap() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.containsKey("tapPort"))
        val runner = InstrumentationRegistry.getInstrumentation()
        val app = runner.targetContext
        check(app.packageName == "io.github.fpqc.doxa.libre.tapbench.debug")
        val cold = requireNotNull(args.getString("cold")).toBooleanStrict()
        val title = requireNotNull(args.getString("tapTitle"))
        val secret = File(app.cacheDir, "usb-sftp.password").readText()
        val target = SftpDestination("127.0.0.1", args.getString("tapPort")!!.toInt(), "reader", "/tap",
            requireNotNull(args.getString("sftpFingerprint")))
        app.getSharedPreferences("reader_user_prefs", Context.MODE_PRIVATE).edit()
            .putString("render_mode", "PAGINATED").commit()
        fun now() = SystemClock.elapsedRealtime()
        fun report(s: String) = runner.sendStatus(2, Bundle().apply { putString("stream", "\n$s\n") })
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity: MainActivity
            lateinit var vm: MainViewModel
            lateinit var sync: LibrarySftp
            scenario.onActivity {
                activity = it
                vm = ViewModelProvider(it)[MainViewModel::class.java]
                sync = requireNotNull(vm.sftp)
                it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            val handler = Handler(Looper.getMainLooper())
            fun frame(): Bitmap {
                val bitmap = Bitmap.createBitmap(180, 400, Bitmap.Config.ARGB_8888)
                val latch = CountDownLatch(1)
                var result = -1
                PixelCopy.request(activity.window, bitmap, { result = it; latch.countDown() }, handler)
                check(latch.await(5, TimeUnit.SECONDS) && result == PixelCopy.SUCCESS)
                return bitmap
            }
            fun save(image: Bitmap, name: String) {
                File(app.cacheDir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            Thread.sleep(1600)
            scenario.onActivity {
                vm.setUnifiedLibrarySection(UnifiedLibrarySection.LIBRARY.persistedValue)
                sync.connect(target, secret) { error("Unexpected host key") }
            }
            val deadline = now() + 45000
            while (sync.busy && now() < deadline) Thread.sleep(25)
            check(sync.connected) { sync.failure.toString() }
            val row = sync.catalog.value.merge(emptyList()).single { it.title == title }
            check(!row.isAvailable && row.bookId !in sync.catalog.value.verified)
            Thread.sleep(1500)
            save(frame(), "library")
            // Pixel 8 Pro portrait, default small rows in fixture order.
            val index = listOf("Small", "Medium", "Large", "Arc").indexOf(title)
            val decor = activity.window.decorView
            check(decor.width == 1008 && decor.height == 2244 && index >= 0)
            val x = decor.width * 0.40f
            val y = (95 + 35 * index) * decor.height / 400f
            if (cold) runBlocking { withContext(Dispatchers.Main) { sync.disconnect() } }
            var start = 0L
            runner.runOnMainSync {
                val down = SystemClock.uptimeMillis()
                for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
                    if (action == MotionEvent.ACTION_UP) start = now()
                    activity.dispatchTouchEvent(event)
                    event.recycle()
                }
            }
            var saved = 0L
            var parsed = 0L
            val samples = mutableListOf<Pair<Long, Bitmap>>()
            while (now() - start < 400000) {
                runner.runOnMainSync {
                    sync.failure?.let { throw AssertionError("Download failed", it) }
                    if (saved == 0L && row.bookId in sync.catalog.value.verified) saved = now()
                    if (parsed == 0L && vm.uiState.value.selectedEpubBook != null) parsed = now()
                }
                check(saved != 0L || sync.busy || now() - start < 3000) { "Tap did not start a transfer" }
                if (parsed != 0L) {
                    val image = frame()
                    samples.add(now() - start to image)
                    if (now() - parsed > 5000) break
                    Thread.sleep(40)
                } else Thread.sleep(20)
            }
            check(parsed >= saved && saved > start && samples.isNotEmpty())
            val reference = samples.last().second
            save(reference, "page")
            check(vm.uiState.value.selectedEpubBook != null && !vm.uiState.value.isLoading)
            val local = runBlocking { AppDatabase.getDatabase(app).recentFileDao().getFileByBookId(row.bookId) }!!
            val file = File(requireNotNull(android.net.Uri.parse(local.uriString).path))
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            assertEquals(row.bookId, digest.digest().hexDigest())
            // Compare the interior, excluding toolbars and the live pagination footer.
            fun pixels(bitmap: Bitmap) = IntArray(160 * 300).also { bitmap.getPixels(it, 0, 160, 10, 50, 160, 300) }
            val expected = pixels(reference)
            val background = expected.toList().groupingBy { it }.eachCount().maxBy { it.value }.key
            fun distance(a: Int, b: Int) = maxOf(kotlin.math.abs((a and 255) - (b and 255)),
                kotlin.math.abs((a shr 8 and 255) - (b shr 8 and 255)), kotlin.math.abs((a shr 16 and 255) - (b shr 16 and 255)))
            val ink = expected.indices.filter { distance(expected[it], background) > 35 }
            check(ink.size > 100) { "Blank page" }
            val first = samples.first { (_, image) ->
                val actual = pixels(image)
                ink.count { distance(actual[it], expected[it]) <= 24 } >= ink.size * 0.95
            }
            save(first.second, "first")
            report("title=$title cold=$cold bytes=${file.length()} savedMs=${saved-start} parsedMs=${parsed-start} " +
                "readableMs=${first.first} samples=${samples.size} digest=ok")
        }
    }
}

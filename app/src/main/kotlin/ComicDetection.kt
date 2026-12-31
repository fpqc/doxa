package io.github.fpqc.doxa

import android.content.Context
import android.graphics.Bitmap
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.ml.ISpeechBubbleDetector
import io.github.fpqc.doxa.ml.SpeechBubble
import io.github.fpqc.doxa.ml.SpeechBubbleDetector
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors.newSingleThreadExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Own the detectors and their single inference thread for the reader's lifetime. */
internal class ComicDetection(
    private val scope: CoroutineScope,
    private val testBook: () -> RecentFileItem?,
    private val banner: (String, Boolean) -> Unit,
) : AutoCloseable {
    private var panelDetector: io.github.fpqc.doxa.ml.IPanelDetector? = null
    private var speechBubbleDetector: ISpeechBubbleDetector? = null

    private val mlDispatcher = newSingleThreadExecutor().asCoroutineDispatcher()
    private val cache = SpeechBubbleCache(scope, mlDispatcher)

    private fun showBanner(message: String, isError: Boolean = false) = banner(message, isError)

    fun hasCachedSpeechBubbles(documentId: String, pageIndex: Int) =
        cache.hasCachedSpeechBubbles(documentId, pageIndex)

    suspend fun detectSpeechBubblesCached(
        documentId: String, pageIndex: Int, bitmap: Bitmap, context: Context,
    ) = cache.get(documentId, pageIndex, bitmap) { runSpeechBubbleDetection(bitmap, context) }

    private fun getOrInitDetector(context: Context): io.github.fpqc.doxa.ml.IPanelDetector? {
        if (panelDetector == null && BuildConfig.DEBUG) {
            val modelFile = File(context.getExternalFilesDir(null), "best_float16.tflite")
            if (modelFile.exists()) {
                try {
                    val clazz = Class.forName(
                        "io.github.fpqc.doxa.ml.ComicPanelDetector",
                        false,
                        context.classLoader
                    )
                    panelDetector = clazz.getConstructor(File::class.java).newInstance(modelFile) as io.github.fpqc.doxa.ml.IPanelDetector
                } catch (e: Exception) {
                    Timber.e(e, "Failed to instantiate ComicPanelDetector via reflection")
                }
            } else {
                Timber.e("Model file best_float16.tflite not found in external files dir")
            }
        }
        return panelDetector
    }

    private fun getOrInitSpeechBubbleDetector(context: Context): ISpeechBubbleDetector? {
        if (speechBubbleDetector == null && BuildConfig.IS_PRO) {
            val modelFile = File(context.getExternalFilesDir(null), "manga_speech_bubble_v3.ort")
            if (modelFile.exists()) {
                try {
                    speechBubbleDetector = SpeechBubbleDetector(modelFile)
                } catch (t: Throwable) {
                    Timber.e(t, "Failed to instantiate SpeechBubbleDetector. Deleting corrupted model.")
                    modelFile.delete()
                }
            } else {
                Timber.e("Model file manga_speech_bubble_v3.ort not found in external files dir")
            }
        }
        return speechBubbleDetector
    }

    suspend fun detectComicPanels(bitmap: Bitmap, context: Context): List<android.graphics.RectF> {
        return withContext(mlDispatcher) {
            try {
                val detector = getOrInitDetector(context)
                detector?.detectPanels(bitmap) ?: emptyList()
            } catch (e: Exception) {
                Timber.e(e, "Error during panel detection")
                emptyList()
            }
        }
    }

    private suspend fun runSpeechBubbleDetection(
        bitmap: Bitmap,
        context: Context,
        confidenceThreshold: Float = 0.1f
    ): List<SpeechBubble> {
        return withContext(mlDispatcher) {
            try {
                val detector = getOrInitSpeechBubbleDetector(context)
                if (detector == null) {
                    Timber.tag("BubbleZoom").w("ViewModel: Detector is null!")
                    return@withContext emptyList()
                }
                detector.detectBubbles(bitmap, confidenceThreshold)
            } catch (e: Exception) {
                Timber.tag("BubbleZoom").e(e, "ViewModel: Error during speech bubble detection")
                emptyList()
            }
        }
    }

    suspend fun detectSpeechBubbles(bitmap: Bitmap, context: Context): List<SpeechBubble> {
        Timber.tag("BubbleZoom").d("ViewModel: detectSpeechBubbles called")
        val bubbles = runSpeechBubbleDetection(bitmap, context)
        Timber.tag("BubbleZoom").d("ViewModel: detectSpeechBubbles returning ${bubbles.size} bubbles")
        return bubbles
    }

    val speechBubbleModelDownloadProgress = MutableStateFlow<Float?>(null)

    fun isSpeechBubbleModelAvailable(context: Context): Boolean {
        return File(context.getExternalFilesDir(null), "manga_speech_bubble_v3.ort").exists()
    }

    fun downloadSpeechBubbleModel(context: Context) {
        if (speechBubbleModelDownloadProgress.value != null) return
        scope.launch(Dispatchers.IO) {
            speechBubbleModelDownloadProgress.value = 0f
            var success = false
            val modelFile = File(context.getExternalFilesDir(null), "manga_speech_bubble_v3.ort")
            val tempFile = File(context.getExternalFilesDir(null), "manga_speech_bubble_v3.ort.tmp")
            val urlString = "https://huggingface.co/1m4ryan/speech-bubble-detector/resolve/main/manga_speech_bubble_v3.ort"

            var downloadedBytes = if (tempFile.exists()) tempFile.length() else 0L
            val maxRetries = 3
            var retryCount = 0

            while (retryCount < maxRetries && !success) {
                try {
                    val url = java.net.URL(urlString)
                    val connection = url.openConnection() as java.net.HttpURLConnection

                    if (downloadedBytes > 0) {
                        connection.setRequestProperty("Range", "bytes=$downloadedBytes-")
                    }

                    connection.connectTimeout = 15000
                    connection.readTimeout = 15000
                    connection.connect()

                    val responseCode = connection.responseCode
                    val isPartial = responseCode == java.net.HttpURLConnection.HTTP_PARTIAL

                    if (responseCode == java.net.HttpURLConnection.HTTP_OK && downloadedBytes > 0) {
                        downloadedBytes = 0L
                    } else if (responseCode != java.net.HttpURLConnection.HTTP_OK && !isPartial) {
                        throw Exception("HTTP error code: $responseCode")
                    }

                    val contentLength = connection.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
                    val totalFileLength = if (contentLength != -1L) downloadedBytes + contentLength else -1L

                    val input = connection.inputStream
                    val output = FileOutputStream(tempFile, isPartial)
                    val data = ByteArray(16 * 1024)
                    var count: Int

                    while (input.read(data).also { count = it } != -1) {
                        output.write(data, 0, count)
                        downloadedBytes += count
                        if (totalFileLength > 0) {
                            speechBubbleModelDownloadProgress.value = (downloadedBytes.toFloat() / totalFileLength).coerceIn(0f, 1f)
                        }
                    }
                    output.flush()
                    output.close()
                    input.close()

                    if (tempFile.exists() && tempFile.length() > 0) {
                        if (modelFile.exists()) modelFile.delete()
                        if (tempFile.renameTo(modelFile)) {
                            success = true
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Failed to download Bubble Zoom model, attempt ${retryCount + 1}")
                    retryCount++
                    if (retryCount >= maxRetries) break
                    delay(2000)
                    downloadedBytes = if (tempFile.exists()) tempFile.length() else 0L
                }
            }

            speechBubbleModelDownloadProgress.value = null
            withContext(Dispatchers.Main) {
                if (success) {
                    showBanner("Bubble Zoom model downloaded successfully!")
                } else {
                    showBanner("Download failed. Please keep the app open during download.", isError = true)
                }
            }
        }
    }

    fun testSpeechBubbleDetection(context: Context) {
        scope.launch(mlDispatcher) {
            try {
                val modelFile = File(context.getExternalFilesDir(null), "manga_speech_bubble_v3.ort")
                if (!modelFile.exists()) {
                    withContext(Dispatchers.Main) { showBanner("ONNX Model not found", isError = true) }
                    return@launch
                }

                val cbzItem = testBook()

                if (cbzItem == null) {
                    withContext(Dispatchers.Main) { showBanner("No CBZ found in Library.", isError = true) }
                    return@launch
                }

                val uri = cbzItem.getUri() ?: return@launch
                Timber.d("BUBBLE TEST START: ${cbzItem.displayName}")

                var cacheFile: File? = null
                try {
                    Timber.d("Initializing Speech Bubble Detector...")
                    val detector = getOrInitSpeechBubbleDetector(context) ?: run {
                        withContext(Dispatchers.Main) { showBanner("ONNX Model could not be loaded", isError = true) }
                        return@launch
                    }
                    Timber.d("Detector successfully initialized. Copying CBZ to cache...")

                    cacheFile = File(context.cacheDir, "temp_test_bubble.cbz")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        cacheFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    Timber.d("CBZ copied to cache successfully. Opening archive...")

                    val archiveDoc = io.github.fpqc.doxa.pdf.ArchiveDocumentWrapper(cacheFile)
                    val totalPages = archiveDoc.getPageCount()
                    Timber.d("Archive opened. Total pages: $totalPages")

                    val targetIndex = 2
                    if (targetIndex < totalPages) {
                        Timber.d("Reading page $targetIndex...")
                        val page = archiveDoc.openPage(targetIndex)
                        if (page != null) {
                            val w = page.getPageWidthPoint()
                            val h = page.getPageHeightPoint()
                            if (w > 0 && h > 0) {
                                Timber.d("Rendering bitmap: $w x $h...")
                                val bitmap = androidx.core.graphics.createBitmap(w, h)
                                page.renderPageBitmap(bitmap, 0, 0, w, h, false)

                                Timber.d("Running ONNX Inference...")
                                val pageStartTime = System.currentTimeMillis()
                                val bubbles = detector.detectBubbles(bitmap, confidenceThreshold = 0.4f)
                                val pageDuration = System.currentTimeMillis() - pageStartTime

                                val logLine = "Page $targetIndex: ${pageDuration}ms (Found ${bubbles.size} bubbles)"
                                Timber.d(">>> [BUBBLE] $logLine")

                                withContext(Dispatchers.Main) {
                                    showBanner("Bubble Test Complete! $logLine")
                                }
                                bitmap.recycle()
                            }
                            page.close()
                        }
                    } else {
                        Timber.e("Page $targetIndex out of bounds")
                        withContext(Dispatchers.Main) {
                            showBanner("CBZ does not have a 3rd page.", isError = true)
                        }
                    }
                    archiveDoc.close()
                    Timber.d("Archive closed cleanly.")
                } finally {
                    cacheFile?.delete()
                }
            } catch (t: Throwable) {
                Timber.e(t, "Fatal error during bubble test")
            }
        }
    }

    fun testPanelDetection(context: Context) {
        scope.launch(mlDispatcher) {
            try {
                val modelFile = File(context.getExternalFilesDir(null), "best_float16.tflite")
                if (!modelFile.exists()) {
                    withContext(Dispatchers.Main) { showBanner("Model not found", isError = true) }
                    return@launch
                }

                val cbzItem = testBook()

                if (cbzItem == null) {
                    withContext(Dispatchers.Main) { showBanner("No CBZ found in Library.", isError = true) }
                    return@launch
                }

                val uri = cbzItem.getUri() ?: return@launch
                Timber.d("BATCH TEST START: ${cbzItem.displayName}")

                var cacheFile: File? = null
                try {
                    val detector = getOrInitDetector(context) ?: run {
                        withContext(Dispatchers.Main) { showBanner("Model could not be loaded", isError = true) }
                        return@launch
                    }
                    cacheFile = File(context.cacheDir, "temp_test_batch.cbz")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        cacheFile.outputStream().use { output -> input.copyTo(output) }
                    }

                    // 1. Initialize Model Once
                    val initStartTime = System.currentTimeMillis()
                    val initDuration = System.currentTimeMillis() - initStartTime
                    Timber.d(">>> [BATCH] Model Initialization: ${initDuration}ms")

                    val archiveDoc = io.github.fpqc.doxa.pdf.ArchiveDocumentWrapper(cacheFile)
                    val totalPages = archiveDoc.getPageCount()

                    val startIndex = 3
                    val numPagesToTest = 10
                    val endIndex = minOf(startIndex + numPagesToTest - 1, totalPages - 1)

                    val resultsLog = StringBuilder()
                    resultsLog.append("Batch Results:\n")

                    // 2. Loop through pages
                    for (i in startIndex..endIndex) {
                        val page = archiveDoc.openPage(i)
                        if (page != null) {
                            val w = page.getPageWidthPoint()
                            val h = page.getPageHeightPoint()
                            if (w > 0 && h > 0) {
                                val bitmap = androidx.core.graphics.createBitmap(w, h)
                                page.renderPageBitmap(bitmap, 0, 0, w, h, false)

                                // Measure precise inference time
                                val pageStartTime = System.currentTimeMillis()
                                val panels = detector.detectPanels(bitmap)
                                val pageDuration = System.currentTimeMillis() - pageStartTime

                                val logLine = "Page $i: ${pageDuration}ms (Found ${panels.size} panels)"
                                Timber.d(">>>[BATCH] $logLine")
                                resultsLog.append("$logLine\n")
                                bitmap.recycle()
                                delay(20)
                            }
                            page.close()
                        }
                    }
                    archiveDoc.close()

                    withContext(Dispatchers.Main) {
                        Timber.i(resultsLog.toString())
                        showBanner("Batch test complete! Check logs for page-by-page timings.")
                    }

                } finally {
                    cacheFile?.delete()
                }
            } catch (e: Exception) {
                Timber.e(e, "Batch test failed")
            }
        }
    }

    override fun close() {
        panelDetector?.close()
        panelDetector = null

        speechBubbleDetector?.close()
        speechBubbleDetector = null
        cache.clear()
        mlDispatcher.close()
    }
}

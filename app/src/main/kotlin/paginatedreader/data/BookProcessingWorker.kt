/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.paginatedreader.data

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import timber.log.Timber
import androidx.annotation.RequiresApi
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import io.github.fpqc.doxa.SafeWorkManager
import io.github.fpqc.doxa.applyBookReplacementsToHtmlDocument
import io.github.fpqc.doxa.epub.epubContentFilePath
import io.github.fpqc.doxa.paginatedreader.PaginationStylesheets
import io.github.fpqc.doxa.paginatedreader.AndroidHtmlResourceResolver
import io.github.fpqc.doxa.paginatedreader.FontFaceInfo
import io.github.fpqc.doxa.paginatedreader.MathMLRenderer
import io.github.fpqc.doxa.paginatedreader.Page
import io.github.fpqc.doxa.paginatedreader.sharedPaginationChapterContentVersion
import io.github.fpqc.doxa.paginatedreader.androidHtmlToSemanticBlocks
import io.github.fpqc.doxa.paginatedreader.loadFontFamilies
import io.github.fpqc.doxa.paginatedreader.semanticBlockModule
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferencesJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import io.github.fpqc.doxa.paginatedreader.serialization.withBookFonts
import kotlinx.serialization.protobuf.ProtoNumber
import io.github.fpqc.doxa.paginatedreader.parseBookHtml
import org.jsoup.nodes.Element
import java.io.File
import kotlin.math.abs
import kotlin.coroutines.coroutineContext

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SerializableEpubChapter(
    @ProtoNumber(1) val htmlContent: String,
    @ProtoNumber(2) val title: String,
    @ProtoNumber(3) val absPath: String,
    @ProtoNumber(4) val htmlFilePath: String = absPath,
    @ProtoNumber(5) val textLength: Int = 0,
    @ProtoNumber(6) val textHash: Int = 0
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class BookProcessingInput(
    @ProtoNumber(1) val chapters: List<SerializableEpubChapter>,
    @ProtoNumber(2) val userAgentStylesheet: String,
    @ProtoNumber(3) val bookCss: Map<String, String>,
    @ProtoNumber(4) val baseFontSizeSp: Float,
    @ProtoNumber(5) val density: Float,
    @ProtoNumber(6) val constraintsMaxWidth: Int,
    @ProtoNumber(7) val constraintsMaxHeight: Int,
    @ProtoNumber(8) val fontFaces: List<FontFaceInfo> = emptyList(),
    @ProtoNumber(9) val styleConfigHash: Int = 0,
    @ProtoNumber(10) val bookReplacementPreferencesJson: String = "",
    @ProtoNumber(11) val bookReplacementFileId: String = "",
    @ProtoNumber(12) val bookLanguage: String = "",
    @ProtoNumber(13) val sourceSpine: io.github.fpqc.doxa.epub.SourceSpine? = null,
    @ProtoNumber(14) val dark: Boolean = false
)

// The preliminary image pass only needs <img> and SVG <image>. Lazy chapters
// have no inline HTML, and ordinary prose needs no second DOM.
internal fun imageDimensionCandidates(html: String): List<Element> {
    if (!html.contains("<im", ignoreCase = true)) return emptyList()
    return parseBookHtml(html).select("img, image")
}

@OptIn(ExperimentalSerializationApi::class)
class BookProcessingWorker(
    private val appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        const val WORK_TAG = "book-processing"
        private const val KEY_GENERATION = "processingGeneration"
        private const val KEY_BOOK_ID = "bookId"
        private const val KEY_EXTRACTION_BASE_PATH = "extractionBasePath"
        private const val KEY_INPUT_FILE_PATH = "inputFilePath"
        private const val KEY_ESTIMATED_TOTAL_PAGES = "estimatedTotalPages"
        private const val KEY_START_CHAPTER_INDEX = "startChapterIndex"

        private fun uniqueWorkName(bookId: String): String = "process_$bookId"

        fun cancelForBook(context: Context, bookId: String) {
            SafeWorkManager.cancelUniqueWork(context, uniqueWorkName(bookId))
            Timber.i("Cancelled stale background processing for book: $bookId")
        }

        fun enqueue(
            context: Context,
            bookId: String,
            extractionBasePath: String,
            estimatedTotalPages: Int,
            processingInput: BookProcessingInput,
            startChapterIndex: Int
        ) {
            val tempFile = File.createTempFile("proc_input_", ".proto", context.cacheDir)
            val proto = ProtoBuf { serializersModule = semanticBlockModule }
            tempFile.writeBytes(proto.encodeToByteArray(processingInput))

            val workData = Data.Builder()
                .putInt(KEY_GENERATION, LATEST_PROCESSING_VERSION)
                .putString(KEY_BOOK_ID, bookId)
                .putString(KEY_EXTRACTION_BASE_PATH, extractionBasePath)
                .putInt(KEY_ESTIMATED_TOTAL_PAGES, estimatedTotalPages)
                .putString(KEY_INPUT_FILE_PATH, tempFile.absolutePath)
                .putInt(KEY_START_CHAPTER_INDEX, startChapterIndex)
                .build()

            val workRequest = OneTimeWorkRequestBuilder<BookProcessingWorker>()
                .setInputData(workData)
                .addTag(WORK_TAG)
                // Retry timing only; extraction is local compute, no constraints.
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    30L,
                    java.util.concurrent.TimeUnit.SECONDS
                )
                .build()

            SafeWorkManager.enqueueUniqueWork(
                context,
                uniqueWorkName(bookId),
                ExistingWorkPolicy.REPLACE,
                workRequest
            )
            Timber.i("Enqueued latest background processing for book: $bookId config=${processingInput.styleConfigHash}")
        }
    }

    private fun precalculateImageDimensions(
        chapters: List<SerializableEpubChapter>,
        extractionBasePath: String
    ): Map<String, Pair<Float, Float>> {
        val dimensionsCache = mutableMapOf<String, Pair<Float, Float>>()
        Timber.i("Starting pre-scan to calculate image dimensions...")
        for (chapter in chapters) {
            imageDimensionCandidates(chapter.htmlContent).forEach { element ->
                val srcAttr = if (element.tagName() == "img") "src" else "href"
                val src = element.attr(srcAttr).ifBlank { element.attr("xlink:href") }

                if (src.isNotBlank()) {
                    val imagePath = AndroidHtmlResourceResolver
                        .resolvePath(chapter.absPath, extractionBasePath, src)
                        ?: return@forEach
                    val imageFile = File(imagePath)

                    // If not already cached, read dimensions from disk
                    if (imagePath !in dimensionsCache && imageFile.exists()) {
                        try {
                            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(imagePath, options)
                            if (options.outWidth > 0 && options.outHeight > 0) {
                                dimensionsCache[imagePath] = Pair(options.outWidth.toFloat(), options.outHeight.toFloat())
                            }
                        } catch (e: Exception) {
                            Timber.e(e, "Could not decode image bounds during pre-scan for $imagePath")
                        }
                    }
                }
            }
        }
        Timber.i("Pre-calculated dimensions for ${dimensionsCache.size} unique images.")
        return dimensionsCache
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val bookId = inputData.getString(KEY_BOOK_ID) ?: return@withContext Result.failure()
        val extractionBasePath = inputData.getString(KEY_EXTRACTION_BASE_PATH) ?: return@withContext Result.failure()
        val estimatedTotalPages = inputData.getInt(KEY_ESTIMATED_TOTAL_PAGES, 0)
        val inputFilePath = inputData.getString(KEY_INPUT_FILE_PATH) ?: return@withContext Result.failure()
        val startChapterIndex = inputData.getInt(KEY_START_CHAPTER_INDEX, 0)

        val inputFile = File(inputFilePath)
        if (!inputFile.exists()) return@withContext Result.failure()

        val generation = inputData.getInt(KEY_GENERATION, -1)
        if (generation != LATEST_PROCESSING_VERSION) {
            inputFile.delete()
            return@withContext Result.failure()
        }
        val proto = ProtoBuf { serializersModule = semanticBlockModule }
        val db = BookCacheDatabase.getDatabase(appContext)
        var discardInput = true
        val mathMLRenderer = MathMLRenderer(appContext)

        try {
            Timber.i("Worker starting for book: $bookId")

            val input = proto.decodeFromByteArray<BookProcessingInput>(inputFile.readBytes())
            val chapters = ChapterProcessor(bookId, input, extractionBasePath, db, proto, mathMLRenderer)
            val numCores = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
            val chaptersToProcess = input.chapters.withIndex().toList()
                .sortedBy { (index, _) -> abs(index - startChapterIndex) }

            Timber.d("Preparing to process ${chaptersToProcess.size} chapters.")

            Timber.i("Worker processing with up to $numCores threads, prioritizing around chapter $startChapterIndex.")

            chaptersToProcess.chunked(numCores).forEach { chunk ->
                coroutineContext.ensureActive()
                Timber.d("Processing a chunk of ${chunk.size} chapters.")
                val deferreds = chunk.map { (index, chapter) ->
                    async { chapters.processChapter(index, chapter) }
                }
                val batch = deferreds.awaitAll().filterNotNull()
                if (batch.isNotEmpty()) {
                    // Keep worker order for duplicate IDs. Only bytes and anchors survive the batch.
                    val processedChapters = batch.map { it.first }
                    val allAnchors = batch.flatMap { it.second }
                    coroutineContext.ensureActive()
                    if (!db.bookCacheDao().publishWorkerBatch(bookId, generation, processedChapters, allAnchors, null)) {
                        return@withContext Result.failure()
                    }
                    Timber.i("Worker cached a batch of ${processedChapters.size} chapters for book $bookId.")
                }
            }
            coroutineContext.ensureActive()
            if (!db.bookCacheDao().publishWorkerBatch(bookId, generation, emptyList(), emptyList(), estimatedTotalPages)) {
                return@withContext Result.failure()
            }
            val sourceManifest = prepareManifest(input, bookId, extractionBasePath, numCores, db, chapters.pageProto, generation)
            Timber.i("[BG_PROC] Finished processing all chapters for book $bookId.")

            val output = Data.Builder().putString("sourceManifest", sourceManifest).build()
            return@withContext Result.success(output)
        } catch (e: CancellationException) {
            // WorkManager can stop and reschedule the same request. Its input path is immutable.
            discardInput = discardStoppedWorkerInput(stopReason)
            Timber.i("Background processing cancelled for book $bookId")
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Error in pagination worker for book $bookId")
            return@withContext Result.failure()
        } finally {
            if (discardInput) inputFile.delete()
            mathMLRenderer.destroy()
        }
    }

    private inner class ChapterProcessor(
        private val bookId: String, private val input: BookProcessingInput,
        private val extractionBasePath: String, private val db: BookCacheDatabase,
        private val proto: ProtoBuf, private val mathMLRenderer: MathMLRenderer,
    ) {
        private val math = WorkerMathStartup(mathMLRenderer::awaitReady)
        private val bookReplacementPreferences = ReaderBookReplacementPreferencesJson.decodeOrEmpty(
            input.bookReplacementPreferencesJson,
        )
        private val density = Density(input.density)
        private val constraints = Constraints(maxWidth = input.constraintsMaxWidth, maxHeight = input.constraintsMaxHeight)
        private val stylesheets = PaginationStylesheets(
            input.userAgentStylesheet, input.bookCss, input.baseFontSizeSp, density.density,
            constraints, input.sourceSpine != null, input.dark,
        )
        private val imageDimensionsCache = precalculateImageDimensions(input.chapters, extractionBasePath)
        private val fontFamilyMap = loadFontFamilies(input.fontFaces, extractionBasePath)
        val pageProto = proto.withBookFonts(fontFamilyMap)

        suspend fun processChapter(index: Int, chapter: SerializableEpubChapter): Pair<ProcessedChapter, List<AnchorIndexEntry>>? {
            coroutineContext.ensureActive()
            if (db.bookCacheDao().hasProcessedChapter(bookId, index, input.styleConfigHash)) return null
            val htmlToParse = chapter.htmlContent.ifBlank {
                val backingFile = File(extractionBasePath, epubContentFilePath(chapter.htmlFilePath))
                if (backingFile.exists()) {
                    backingFile.readText()
                } else {
                    ""
                }
            }
            if (htmlToParse.isBlank()) {
                Timber.w("[BG_PROC] Skipping chapter $index because no HTML content was available.")
                return null
            }

            val document = parseBookHtml(htmlToParse, chapter.absPath)
            document.outputSettings().prettyPrint(false)
            val svgResults = renderChapterMath(document, index, mathMLRenderer, math)
            applyBookReplacementsToHtmlDocument(
                document = document,
                preferences = bookReplacementPreferences,
                fileId = input.bookReplacementFileId,
            )
            coroutineContext.ensureActive()
            val processedHtml = document.outerHtml()
            val semanticBlocks = androidHtmlToSemanticBlocks(
                html = processedHtml, bookLanguage = input.bookLanguage,
                cssRules = stylesheets.rules,
                textStyle = stylesheets.parseStyle,
                chapterAbsPath = chapter.absPath,
                extractionBasePath = extractionBasePath,
                density = density,
                fontFamilyMap = fontFamilyMap,
                constraints = constraints,
                imageDimensionsCache = imageDimensionsCache,
                mathSvgCache = svgResults,
                adaptThemeColors = false, dark = stylesheets.dark,
                // Inline rules collect their own mutable condition stack per task.
                media = stylesheets.chapterMedia()
            )
            coroutineContext.ensureActive()
            val protoBytes = proto.encodeToByteArray(semanticBlocks)
            return ProcessedChapter(
                bookId = bookId,
                chapterIndex = index,
                contentBlocksProto = protoBytes,
                estimatedPageCount = estimateSemanticPageCount(semanticBlocks),
                styleConfigHash = input.styleConfigHash
            ) to extractAnchorsFromBlocks(bookId, index, semanticBlocks)
        }
    }

    private suspend fun prepareManifest(
        input: BookProcessingInput, bookId: String, extractionBasePath: String,
        numCores: Int, db: BookCacheDatabase, pageProto: ProtoBuf, generation: Int,
    ) = input.sourceSpine?.let { spine ->
        try {
            SourceArtifacts(appContext.cacheDir, bookId, input).prepare(
                spine, File(extractionBasePath), numCores,
                measured = { index, html ->
                    val chapter = input.chapters[index]
                    val cached = db.bookCacheDao().getPageCache(bookId, input.styleConfigHash, index)
                        ?: return@prepare null
                    val version = sharedPaginationChapterContentVersion(
                        chapter.absPath, chapter.htmlFilePath, chapter.htmlContent, chapter.textLength,
                        chapter.textHash, html.size.toLong(), java.util.zip.CRC32().apply { update(html) }.value
                    )
                    if (cached.contentVersion != version) return@prepare null
                    pageProto.decodeFromByteArray<List<Page>>(cached.pagesProto).takeIf { it.size == cached.pageCount }
                }
            ) { db.bookCacheDao().getProcessedBook(bookId)?.processingVersion == generation }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Timber.e(error, "Source index preparation failed")
            null
        }
    }

    private fun estimateSemanticPageCount(
        blocks: List<io.github.fpqc.doxa.paginatedreader.SemanticBlock>
    ): Int {
        var charCount = 0

        fun walk(block: io.github.fpqc.doxa.paginatedreader.SemanticBlock) {
            when (block) {
                is io.github.fpqc.doxa.paginatedreader.SemanticTextBlock -> {
                    charCount += block.text.length
                }
                is io.github.fpqc.doxa.paginatedreader.SemanticFlexContainer -> block.children.forEach(::walk)
                is io.github.fpqc.doxa.paginatedreader.SemanticTable -> {
                    block.rows.forEach { row -> row.forEach { cell -> cell.content.forEach(::walk) } }
                }
                is io.github.fpqc.doxa.paginatedreader.SemanticList -> block.items.forEach(::walk)
                is io.github.fpqc.doxa.paginatedreader.SemanticWrappingBlock -> block.paragraphsToWrap.forEach(::walk)
                else -> Unit
            }
        }

        blocks.forEach(::walk)
        return ((charCount + 2_499) / 2_500).coerceAtLeast(1)
    }
}

internal fun extractAnchorsFromBlocks(
    bookId: String,
    chapterIndex: Int,
    blocks: List<io.github.fpqc.doxa.paginatedreader.SemanticBlock>
): List<AnchorIndexEntry> {
    val anchors = mutableListOf<AnchorIndexEntry>()

    fun walk(block: io.github.fpqc.doxa.paginatedreader.SemanticBlock) {
        // 1. Check block ID
        block.elementId?.let {
            anchors.add(AnchorIndexEntry(bookId, it, chapterIndex, block.blockIndex))
        }

        // 2. Check Span IDs (Inline anchors)
        if (block is io.github.fpqc.doxa.paginatedreader.SemanticTextBlock) {
            block.spans.forEach { span ->
                span.elementId?.let {
                    anchors.add(AnchorIndexEntry(bookId, it, chapterIndex, block.blockIndex))
                }
            }
        }

        // 3. Recurse
        when (block) {
            is io.github.fpqc.doxa.paginatedreader.SemanticFlexContainer -> block.children.forEach { walk(it) }
            is io.github.fpqc.doxa.paginatedreader.SemanticTable -> block.rows.flatten().forEach { cell -> cell.content.forEach { walk(it) } }
            is io.github.fpqc.doxa.paginatedreader.SemanticList -> block.items.forEach { walk(it) }
            is io.github.fpqc.doxa.paginatedreader.SemanticWrappingBlock -> {
                walk(block.floatedImage)
                block.paragraphsToWrap.forEach { walk(it) }
            }
            else -> {}
        }
    }

    blocks.forEach { walk(it) }
    return anchors
}

// awaitReady starts a WebView. Concurrent files share one startup, and a
// configuration containing only cached or non-math content never starts it.
internal class WorkerMathStartup(private val start: suspend () -> Boolean) {
    private val lock = Mutex()
    private var ready: Boolean? = null

    suspend fun prepare(hasMathML: Boolean, hasTeX: Boolean) {
        if (!hasMathML && !hasTeX) return
        lock.withLock {
            if (ready == null) ready = start()
            check(ready == true) { "MathMLRenderer failed to initialize" }
        }
    }
}

internal fun discardStoppedWorkerInput(reason: Int): Boolean =
    reason == androidx.work.WorkInfo.STOP_REASON_CANCELLED_BY_APP

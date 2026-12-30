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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import io.github.fpqc.doxa.SafeWorkManager
import io.github.fpqc.doxa.applyBookReplacementsToHtmlDocument
import io.github.fpqc.doxa.epub.epubContentFilePath
import io.github.fpqc.doxa.paginatedreader.CssParser
import io.github.fpqc.doxa.paginatedreader.AndroidHtmlResourceResolver
import io.github.fpqc.doxa.paginatedreader.FontFaceInfo
import io.github.fpqc.doxa.paginatedreader.MathMLRenderer
import io.github.fpqc.doxa.paginatedreader.Page
import io.github.fpqc.doxa.paginatedreader.sharedPaginationChapterContentVersion
import io.github.fpqc.doxa.paginatedreader.OptimizedCssRules
import io.github.fpqc.doxa.paginatedreader.RenderResult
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
import org.jsoup.Jsoup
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
        val mathMLRenderer = MathMLRenderer(appContext)

        try {
            Timber.i("Worker starting for book: $bookId")

            val math = WorkerMathStartup(mathMLRenderer::awaitReady)
            val input = proto.decodeFromByteArray<BookProcessingInput>(inputFile.readBytes())
            val bookReplacementPreferences = ReaderBookReplacementPreferencesJson.decodeOrEmpty(
                input.bookReplacementPreferencesJson,
            )
            Timber.i("Worker decoded input. Number of chapters received: ${input.chapters.size}")

            // Worker now reconstructs everything it needs for a pure light-theme processing run.
            val density = Density(input.density)
            val constraints = Constraints(maxWidth = input.constraintsMaxWidth, maxHeight = input.constraintsMaxHeight)
            val textStyle = TextStyle(color = Color.Black, fontSize = input.baseFontSizeSp.sp) // Hardcode light theme values

            val dark = input.sourceSpine != null && input.dark
            val sheetMedia = input.sourceSpine?.let { io.github.fpqc.doxa.paginatedreader.SourceMedia() }
            var parsingCssRules = OptimizedCssRules()
            val uaResult = CssParser.parse(
                cssContent = input.userAgentStylesheet,
                cssPath = null,
                baseFontSizeSp = textStyle.fontSize.value,
                density = density.density,
                constraints = constraints,
                isDarkTheme = dark,
                adaptThemeColors = false, media = sheetMedia
            )
            parsingCssRules = parsingCssRules.merge(uaResult.rules)

            input.bookCss.forEach { (path, content) ->
                val bookCssResult = CssParser.parse(
                    cssContent = content,
                    cssPath = path,
                    baseFontSizeSp = textStyle.fontSize.value,
                    density = density.density,
                    constraints = constraints,
                    isDarkTheme = dark,
                    adaptThemeColors = false, media = sheetMedia
                )
                parsingCssRules = parsingCssRules.merge(bookCssResult.rules)
            }

            val imageDimensionsCache = precalculateImageDimensions(input.chapters, extractionBasePath)
            val fontFamilyMap = loadFontFamilies(input.fontFaces, extractionBasePath)
            val pageProto = proto.withBookFonts(fontFamilyMap)

            val numCores = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
            val chaptersToProcess = input.chapters.withIndex().toList()
                .sortedBy { (index, _) -> abs(index - startChapterIndex) }

            Timber.d("Preparing to process ${chaptersToProcess.size} chapters.")

            Timber.i("Worker processing with up to $numCores threads, prioritizing around chapter $startChapterIndex.")

            chaptersToProcess.chunked(numCores).forEach { chunk ->
                coroutineContext.ensureActive()
                Timber.d("Processing a chunk of ${chunk.size} chapters.")
                val deferreds = chunk.map { (index, chapter) ->
                    async {
                        coroutineContext.ensureActive()
                        Timber.d("Async task started for chapter index $index.")
                        if (!db.bookCacheDao().hasProcessedChapter(bookId, index, input.styleConfigHash)) {
                            Timber.d("[BG_PROC] Caching chapter $index: ${chapter.title}")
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
                                return@async null
                            }

                            val document = parseBookHtml(htmlToParse, chapter.absPath)
                            document.outputSettings().prettyPrint(false)
                            val mathElements = document.select("math")
                            val svgResults = mutableMapOf<String, String>()

                            // Markdown import renders `$...$`/`$$...$$` to inline
                            // SVG at import time (see SingleFileImporter), so no
                            // span.math-* markers are expected here. Any that do
                            // appear (e.g. books imported by an older build) are
                            // still rendered for completeness.
                            data class MarkdownEquation(val tex: String, val display: Boolean)
                            val markdownEquations = LinkedHashMap<Element, MarkdownEquation>()
                            document.select("span.math-inline").forEach { el ->
                                val tex = el.text()
                                if (tex.isNotBlank()) markdownEquations[el] = MarkdownEquation(tex, display = false)
                            }
                            document.select("span.math-display").forEach { el ->
                                val tex = el.text()
                                if (tex.isNotBlank()) markdownEquations[el] = MarkdownEquation(tex, display = true)
                            }

                            math.prepare(mathElements.isNotEmpty(), markdownEquations.isNotEmpty())
                            if (mathElements.isNotEmpty()) {
                                Timber.d("Chapter $index (Background Worker): Found ${mathElements.size} MathML elements to process.")
                                mathElements.forEachIndexed { i, element ->
                                    val uniqueId = "math-ch${index}-eq${i}"
                                    val altText = element.attr("alttext").ifBlank { "Equation" }
                                    val placeholder = Element("math-placeholder").attr("id", uniqueId)

                                    when (val result = mathMLRenderer.render(element.outerHtml(), altText)) {
                                        is RenderResult.Success -> {
                                            Timber.d("Chapter $index (Background Worker): Render SUCCESS for $uniqueId")
                                            val svgDoc = Jsoup.parse(result.svg)
                                            val svgElement = svgDoc.selectFirst("svg")
                                            val width = svgElement?.attr("width") ?: "N/A"
                                            val height = svgElement?.attr("height") ?: "N/A"
                                            val viewBox = svgElement?.attr("viewBox") ?: "N/A"
                                            Timber.d("Worker received SVG for '$uniqueId'. width: $width, height: $height, viewBox: $viewBox, length: ${result.svg.length}")
                                            svgResults[uniqueId] = result.svg
                                        }
                                        is RenderResult.Failure -> {
                                            Timber.w("Chapter $index (Background Worker): Render FAILURE for $uniqueId. Alt: ${result.altText}")
                                            placeholder.attr("alttext", result.altText)
                                        }
                                    }
                                    element.replaceWith(placeholder)
                                }
                                Timber.d("Chapter $index (Background Worker): Finished processing MathML. SVG cache has ${svgResults.size} items. Keys: ${svgResults.keys.joinToString()}")
                            }

                            if (markdownEquations.isNotEmpty()) {
                                Timber.d("Chapter $index (Background Worker): Found ${markdownEquations.size} Markdown math spans to process.")
                                markdownEquations.toList().forEachIndexed { i, (element, equation) ->
                                    val uniqueId = "math-ch${index}-eq${mathElements.size + i}"
                                    val placeholder = Element("math-placeholder").attr("id", uniqueId)

                                    when (val result = mathMLRenderer.renderTeX(equation.tex, equation.display, equation.tex)) {
                                        is RenderResult.Success -> {
                                            svgResults[uniqueId] = result.svg
                                        }
                                        is RenderResult.Failure -> {
                                            Timber.w("Chapter $index (Background Worker): TeX render FAILURE for $uniqueId. Tex: ${equation.tex.take(64)}")
                                            placeholder.attr("alttext", result.altText)
                                        }
                                    }
                                    element.replaceWith(placeholder)
                                }
                            }
                            applyBookReplacementsToHtmlDocument(
                                document = document,
                                preferences = bookReplacementPreferences,
                                fileId = input.bookReplacementFileId,
                            )
                            coroutineContext.ensureActive()
                            val processedHtml = document.outerHtml()
                            Timber.d("Chapter $index (Background Worker): Processed HTML contains <math-placeholder>: ${processedHtml.contains("math-placeholder")}")


                            val semanticBlocks = androidHtmlToSemanticBlocks(
                                html = processedHtml, bookLanguage = input.bookLanguage,
                                cssRules = parsingCssRules,
                                textStyle = textStyle,
                                chapterAbsPath = chapter.absPath,
                                extractionBasePath = extractionBasePath,
                                density = density,
                                fontFamilyMap = fontFamilyMap,
                                constraints = constraints,
                                imageDimensionsCache = imageDimensionsCache,
                                mathSvgCache = svgResults,
                                adaptThemeColors = false, dark = dark,
                                // Inline rules collect their own mutable condition stack per task.
                                media = input.sourceSpine?.let { io.github.fpqc.doxa.paginatedreader.SourceMedia() }
                            )
                            coroutineContext.ensureActive()
                            val protoBytes = proto.encodeToByteArray(semanticBlocks)
                            ProcessedChapter(
                                bookId = bookId,
                                chapterIndex = index,
                                contentBlocksProto = protoBytes,
                                estimatedPageCount = estimateSemanticPageCount(semanticBlocks),
                                styleConfigHash = input.styleConfigHash
                            ) to extractAnchorsFromBlocks(bookId, index, semanticBlocks)
                        } else {
                            Timber.d("Chapter $index was already in the database. Skipping.")
                            null
                        }
                    }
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
            // Only use measurements with the same file, occurrence and layout.
            val sourceManifest = input.sourceSpine?.let { spine ->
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
            Timber.i("[BG_PROC] Finished processing all chapters for book $bookId.")

            val output = Data.Builder().putString("sourceManifest", sourceManifest).build()
            return@withContext Result.success(output)
        } catch (e: CancellationException) {
            Timber.i("Background processing cancelled for book $bookId")
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Error in pagination worker for book $bookId")
            return@withContext Result.failure()
        } finally {
            inputFile.delete()
            mathMLRenderer.destroy()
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

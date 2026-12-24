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
package io.github.fpqc.doxa.paginatedreader

import android.content.Context
import io.github.fpqc.doxa.shared.reader.ReaderTypographyLayer
import android.os.Build
import timber.log.Timber
import androidx.annotation.RequiresApi
import androidx.collection.LruCache
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import io.github.fpqc.doxa.shared.SearchResult
import io.github.fpqc.doxa.applyBookReplacementsToHtmlDocument
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.epub.matches
import io.github.fpqc.doxa.epub.EpubFragmentLookup
import io.github.fpqc.doxa.epub.contentFilePath
import io.github.fpqc.doxa.epub.plainTextCharacterCount
import io.github.fpqc.doxa.paginatedreader.data.BookCacheDao
import io.github.fpqc.doxa.paginatedreader.data.BookProcessingInput
import io.github.fpqc.doxa.paginatedreader.data.SourceArtifacts
import io.github.fpqc.doxa.paginatedreader.data.IndexedBook
import io.github.fpqc.doxa.paginatedreader.data.BookProcessingWorker
import io.github.fpqc.doxa.paginatedreader.data.ConfigurationCache
import io.github.fpqc.doxa.paginatedreader.data.LATEST_PAGE_CACHE_VERSION
import io.github.fpqc.doxa.paginatedreader.data.LATEST_PROCESSING_VERSION
import io.github.fpqc.doxa.paginatedreader.data.PageCacheEntry
import io.github.fpqc.doxa.paginatedreader.data.PageIndexEntry
import io.github.fpqc.doxa.paginatedreader.data.ProcessedChapter
import io.github.fpqc.doxa.paginatedreader.data.SerializableEpubChapter
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferencesJson
import io.github.fpqc.doxa.tts.PageCharacterRange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import io.github.fpqc.doxa.paginatedreader.serialization.withBookFonts
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

private const val PRIORITY_HIGHEST = 0
private const val PRIORITY_HIGH = 1
private const val PRIORITY_MEDIUM = 2
private const val PRIORITY_LOW = 3
private const val TAG_STABLE_PAGE_NAV = "StablePageNav"

data class TimedWord(val word: String, val startTime: Double, val startOffset: Int)

data class TtsChunk(
    val text: String,
    val sourceCfi: String,
    val startOffsetInSource: Int,
    val timedWords: List<TimedWord> = emptyList(),
    val spokenText: String = text,
    val sentenceId: Long? = null,
    val visibleOffset: Int = -1,
    val sectionTitle: String? = null,
    val authored: SpeechRange? = null,
    val masks: Set<SpeechMask> = emptySet()
) {
    val sourceIndex: Int? get() = sentenceId?.ushr(32)?.toInt()
}

private data class PaginationRequest(val spineIndex: Int, val priority: Int) : Comparable<PaginationRequest> {
    override fun compareTo(other: PaginationRequest): Int {
        val priorityCompare = this.priority.compareTo(other.priority)
        return if (priorityCompare == 0) {
            this.spineIndex.compareTo(other.spineIndex)
        } else {
            priorityCompare
        }
    }
}

private const val PAGE_INDEX_ANCHOR_SEPARATOR = "\u001F"

private fun String.normalizedImageSourceForNavigation(): String {
    return substringBefore('#')
        .substringBefore('?')
        .replace('\\', '/')
        .removePrefix("file://")
        .lowercase()
}

private data class PageNavigationEntry(
    val pageInChapter: Int,
    val firstBlockIndex: Int,
    val lastBlockIndex: Int,
    val firstTextBlockIndex: Int?,
    val firstTextCharOffset: Int,
    val firstTextEndOffset: Int,
    val firstCfi: String?,
    val anchors: Set<String>
)

private const val TxtFormatTraceTag = "TxtFormatTrace"
private const val NATIVE_VERTICAL_LOAD_LOG_TAG = "NativeVerticalLoad"
private val DurablePaginationCacheWriteScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private fun String.txtFormatTracePreview(maxLength: Int = 220): String {
    // Truncate first: previews must stay allocation-bounded even when the
    // caller passes a chapter-sized string.
    val truncated = take(maxLength)
    val suffix = if (length > maxLength) "..." else ""
    return truncated
        .replace("\\", "\\\\")
        .replace("\r", "\\r")
        .replace("\n", "\\n")
        .replace("\t", "\\t")
        .plus(suffix)
        .replace("\"", "\\\"")
}

@OptIn(ExperimentalSerializationApi::class)
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@Stable
class BookPaginator(
    coroutineScope: CoroutineScope,
    private val chapters: List<EpubChapter>,
    private val textMeasurer: TextMeasurer,
    private val constraints: Constraints,
    private val textStyle: TextStyle,
    private val extractionBasePath: String,
    private val density: Density,
    private val fontFamilyMap: Map<String, FontFamily>,
    private val isDarkTheme: Boolean,
    private val themeBackgroundColor: Color,
    private val themeTextColor: Color,
    private val bookId: String,
    private val initialChapterToPaginate: Int,
    private val bookCss: Map<String, String>,
    private val userAgentStylesheet: String,
    private val bookCacheDao: BookCacheDao,
    private val proto: ProtoBuf,
    private val allFontFaces: List<FontFaceInfo>,
    private val context: Context,
    private val mathMLRenderer: MathMLRenderer,
    /** The reader's own typography, applied over the publication's rules. */
    private val typography: ReaderTypographyLayer,
    private val imageSizeMultiplier: Float,
    private val hideImages: Boolean = false,
    private val verticalMarginMultiplier: Float,
    private val bookReplacementPreferences: ReaderBookReplacementPreferences = ReaderBookReplacementPreferences(),
    private val bookReplacementFileId: String? = null,
    private val sourceSpine: io.github.fpqc.doxa.epub.SourceSpine? = null,
    private val bookLanguage: String = "",
    reflowTarget: Locator? = null,
) : IPaginator {
    private val pageProto = proto.withBookFonts(fontFamilyMap)
    internal val spreads = ReadingSpreads()
    internal val browsing = MutableStateFlow(false)
    internal val opening = reflowTarget?.let { OpeningPages(it) }
    internal val sourceCount get() = chapters.size
    internal fun layoutAsync(file: Int) = paginatorScope.async { ensureSpineItemPaginated(file) }
    internal fun reserveOpening(file: Int, count: Int) {
        if (!isDisposed() && file !in finalizedChapterCounts && count > 0) {
            if (count > (chapterPageCounts[file] ?: 0)) updatePageCounts(file, count, provisional = true)
            spreads.published(file, chapterStartPageIndices[file] ?: 0, count)
        }
    }
    override var totalPageCount by mutableIntStateOf(0)
        private set

    override var isLoading by mutableStateOf(true)
        private set

    override var generation by mutableIntStateOf(0)
        private set

    override val pageShiftRequest = MutableSharedFlow<Int>(extraBufferCapacity = 100, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val currentUserChapterIndex = MutableStateFlow(initialChapterToPaginate)

    internal val chapterPageCounts = ConcurrentHashMap<Int, Int>()
    val chapterStartPageIndices = ConcurrentHashMap<Int, Int>()

    private val pageCache = object : LruCache<Int, List<Page>>(12) {
        override fun entryRemoved(evicted: Boolean, key: Int, oldValue: List<Page>, newValue: List<Page>?) {
            Timber.d("Chapter $key pages removed from cache. Evicted: $evicted")
        }
    }

    private val blockCache = object : LruCache<Int, List<ContentBlock>>(15) {
        override fun entryRemoved(evicted: Boolean, key: Int, oldValue: List<ContentBlock>, newValue: List<ContentBlock>?) {
            Timber.d("Chapter $key blocks removed from L2 blockCache. Evicted: $evicted")
        }
    }
    private val chapterCharacterIndex = ConcurrentHashMap<Int, List<PageCharacterRange>>()
    private val chapterCumulativeChars = ConcurrentHashMap<Int, List<Long>>()
    private val chapterTextRangeIndex = ConcurrentHashMap<Int, List<TextRangeIndex>>()
    private val chapterPageNavigationIndex = ConcurrentHashMap<Int, List<PageNavigationEntry>>()
    private val chapterAnchorPageIndex = ConcurrentHashMap<Int, Map<String, Int>>()
    private val expandedAllFontFaces = expandFontFacesWithSiblings(allFontFaces, extractionBasePath)

    private var pageCountsAreAccurate by mutableStateOf(false)
    private val finalizedChapterCounts = ConcurrentHashMap.newKeySet<Int>()
    private var currentConfigHash: Int = 0
    private val enqueueDeferredBookProcessing = AtomicBoolean(false)
    @Volatile
    private var chapterStartSnapshot: IntArray = IntArray(0)

    private val paginationQueue = PriorityBlockingQueue<PaginationRequest>()
    private val chaptersBeingProcessed = ConcurrentHashMap.newKeySet<Int>()
    private val chapterPaginationLocks = ConcurrentHashMap<Int, Mutex>()
    private val chapterBlockLocks = ConcurrentHashMap<Int, Mutex>()
    private val navigationCallbacks = ConcurrentHashMap<Int, MutableList<(List<Page>) -> Unit>>()
    private var paginationWorker: Job? = null
    private val paginatorJob = SupervisorJob(coroutineScope.coroutineContext[Job])
    private val paginatorScope = CoroutineScope(coroutineScope.coroutineContext + paginatorJob)
    @Volatile
    private var disposed = false

    // The initial work queue is distinct from later on-demand page loads.
    @Volatile private var initialWorkScheduled = false
    internal var preparingPageCounts by mutableStateOf(true)
        private set
    internal val hasFinalPageCounts: Boolean
        get() = !isLoading && !preparingPageCounts && totalPageCount > 0 &&
            finalizedChapterCounts.size == chapters.size

    internal val paginationProgress = PaginationProgress(chapters.map { it.plainTextCharacterCount() })
    private val countWrites = PageCountWrites(DurablePaginationCacheWriteScope) { updateAndSaveConfigurationCache() }
    private val measurement = PaginationMeasurement()
    internal fun measurementIdle(): Boolean =
        !isDisposed() && initialWorkScheduled && paginationQueue.isEmpty() &&
            chaptersBeingProcessed.isEmpty() && finalizedChapterCounts.size == chapters.size

    private fun reportFinalCounts() {
        if (isDisposed() || !initialWorkScheduled || paginationQueue.isNotEmpty() ||
            chaptersBeingProcessed.isNotEmpty()) return
        if (finalizedChapterCounts.size == chapters.size) {
            preparingPageCounts = false
            measurement.ready()
        }
    }

    override fun dispose() {
        if (disposed) return
        disposed = true
        measurement.close()
        countWrites.flush()
        paginationQueue.clear()
        navigationCallbacks.clear()
        chaptersBeingProcessed.clear()
        paginationWorker?.cancel()
        paginatorJob.cancel(CancellationException("BookPaginator disposed"))
        isLoading = false
        Timber.i("BookPaginator disposed for book=$bookId configHash=$currentConfigHash")
    }

    private fun isDisposed(): Boolean = disposed || !paginatorJob.isActive

    internal fun getCharactersScrolledInChapter(chapterIndex: Int, pageInChapter: Int): Long {
        val cumulativeCharsList = chapterCumulativeChars[chapterIndex]
        if (cumulativeCharsList.isNullOrEmpty()) {
            return opening?.takeIf { it.target.chapterIndex == chapterIndex }?.before(pageInChapter) ?: 0L
        }

        val scrolledChars = if (pageInChapter > 0) {
            cumulativeCharsList.getOrNull(pageInChapter - 1) ?: cumulativeCharsList.lastOrNull() ?: 0L
        } else {
            0L
        }

        return scrolledChars
    }

    init {
        if (!constraints.hasBoundedHeight) {
            Timber.e("Paginator received UNBOUNDED HEIGHT. Pagination will fail.")
        } else {
            Timber.i("Paginator initializing with constraints: $constraints")
            paginatorScope.launch {
                isLoading = true
                Timber.d("Initialization started.")

                if (chapters.isEmpty()) {
                    totalPageCount = 0
                    preparingPageCounts = false
                    pageCountsAreAccurate = true
                    isLoading = false
                    Timber.w("Paginator initialized with no chapters. Skipping pagination startup.")
                    return@launch
                }

                // 1. Generate config hash before touching semantic cache; processed chapters are style-sensitive.
                coroutineContext.ensureActive()
                currentConfigHash = generateConfigurationHash()
                coroutineContext.ensureActive()

                // Validate the book before reading generation-specific progress metadata.
                val bookProcessingGenerationWasReset = bookCacheDao.ensureCurrentBook(bookId)

                coroutineContext.ensureActive()
                if (isDisposed()) return@launch

                if (!bookProcessingGenerationWasReset) withContext(Dispatchers.IO) {
                    layoutSources?.sentenceCounts()?.let(paginationProgress::useSentenceCounts)
                }
                seedEstimatedPageCounts()

                coroutineContext.ensureActive()
                if (isDisposed()) return@launch
                applyCachedMeasuredPageCounts()
                val startChapter = initialChapterToPaginate.coerceIn(0, chapters.lastIndex)
                val cachedStartPages = loadCachedSpinePages(chapters[startChapter], startChapter)
                val hasTargetSemanticCache = if (cachedStartPages == null) {
                    bookCacheDao.getProcessedChapter(bookId, startChapter, currentConfigHash) != null
                } else {
                    true
                }
                val shouldEnqueueBookProcessing = bookProcessingGenerationWasReset || !hasTargetSemanticCache
                enqueueDeferredBookProcessing.set(shouldEnqueueBookProcessing)
                if (!shouldEnqueueBookProcessing) {
                    BookProcessingWorker.cancelForBook(context, bookId)
                }

                // 4. Start the on-demand paginator after the target cache has already been applied.
                paginationWorker = startPaginationWorker()

                if (cachedStartPages == null) {
                    triggerPagination(startChapter, PRIORITY_HIGHEST)
                }

                isLoading = false
                // Complete this layout's page count without delaying the opening chapter.
                // A navigation request can promote any of these queued chapters.
                for (chapter in chapters.indices) {
                    if (chapter != startChapter && chapter !in finalizedChapterCounts) {
                        triggerPagination(chapter, PRIORITY_LOW + kotlin.math.abs(chapter - startChapter))
                    }
                }
                initialWorkScheduled = true
                reportFinalCounts()
                Timber.i("Paginator initialized. UI is ready.")
            }
        }
    }

    private fun seedEstimatedPageCounts() {
        var runningTotal = 0

        chapters.forEachIndexed { index, chapter ->
            val estimatedCount = PageCountEstimator.estimateChapterPageCount(
                chapter = chapter,
                constraints = constraints,
                textStyle = textStyle,
                density = density
            )

            chapterPageCounts[index] = estimatedCount
            chapterStartPageIndices[index] = runningTotal

            runningTotal += estimatedCount
        }

        totalPageCount = runningTotal
        pageCountsAreAccurate = false
        rebuildChapterStartSnapshot()
        Timber.i("Estimator finished. Estimated total pages: $totalPageCount")
    }

    private fun getAllTextBlocks(blocks: List<ContentBlock>): List<TextContentBlock> {
        return flattenTextContentBlocksForNavigation(blocks)
    }

    private fun generateConfigurationHash(): Int {
        return sharedPaginationLayoutConfigHash(
            listOf(
                "width" to constraints.maxWidth, "dark" to isDarkTheme, "source" to (sourceSpine != null),
                "height" to constraints.maxHeight,
                "fontSize" to textStyle.fontSize.value,
                "lineHeight" to textStyle.lineHeight.value,
                "fontFamily" to textStyle.fontFamily,
                "fontWeight" to (textStyle.fontWeight?.weight ?: 400),
                "fontStyle" to textStyle.fontStyle,
                "letterSpacing" to textStyle.letterSpacing.value,
                "density" to density.density,
                "fontScale" to density.fontScale,
                "textAlign" to typography.textAlign,
                "paragraphGap" to typography.paragraphGapMultiplier,
                "imageScale" to imageSizeMultiplier,
                "hideImages" to hideImages,
                "verticalMargin" to verticalMarginMultiplier,
                "bookReplacements" to bookReplacementPreferences.signatureForFile(bookReplacementFileId),
                "processingVersion" to LATEST_PROCESSING_VERSION,
                "pageCacheVersion" to LATEST_PAGE_CACHE_VERSION,
                "userAgentCss" to userAgentStylesheet.hashCode(),
                "bookLanguage" to bookLanguage,
                "bookCss" to bookCss.hashCode(),
                "fonts" to sharedPaginationFontSignature(expandedAllFontFaces) { source ->
                    val file = java.io.File(source).let { if (it.isAbsolute) it else java.io.File(extractionBasePath, source) }
                    if (file.isFile) "${file.length()}:${file.crc32OrZero()}" else "missing"
                },
            )
        )
    }

    private suspend fun applyCachedMeasuredPageCounts() {
        val measuredCounts = linkedMapOf<Int, Int>()
        val measuredChapters = linkedSetOf<Int>()

        val cachedConfig = bookCacheDao.getConfigurationCache(bookId, currentConfigHash)
        val snapshot = PageCountCacheCodec.decode(cachedConfig?.chapterPageCounts)
        when {
            cachedConfig == null -> Timber.i("Configuration Cache MISS. Using estimates until measured counts are available.")
            snapshot.isVersioned -> Timber.i(
                "Configuration Cache HIT. finalized=${snapshot.finalizedChapters.size}/${chapters.size} measuredCounts=${snapshot.counts.size}"
            )
            else -> Timber.i("Legacy configuration cache found. Ignoring ambiguous page counts and using page-cache metadata instead.")
        }

        if (snapshot.isVersioned) {
            snapshot.finalizedChapters.forEach { chapterIndex ->
                val count = snapshot.counts[chapterIndex]
                if (chapterIndex in chapters.indices && count != null && count > 0) {
                    measuredCounts[chapterIndex] = count
                    measuredChapters += chapterIndex
                }
            }
        }

        val pageMetadata = bookCacheDao.getPageCacheMetadataForConfig(
            bookId = bookId,
            configHash = currentConfigHash,
            processingVersion = LATEST_PROCESSING_VERSION,
            pageCacheVersion = LATEST_PAGE_CACHE_VERSION
        )
        pageMetadata.forEach { metadata ->
            val chapter = chapters.getOrNull(metadata.chapterIndex) ?: return@forEach
            if (metadata.contentVersion == chapterContentVersion(chapter, extractionBasePath) && metadata.pageCount > 0) {
                measuredCounts[metadata.chapterIndex] = metadata.pageCount
                measuredChapters += metadata.chapterIndex
            }
        }

        if (measuredCounts.isEmpty()) {
            Timber.i("No compatible measured page counts found. Estimated counts remain active.")
            return
        }

        measuredCounts.forEach { (chapterIndex, count) ->
            chapterPageCounts[chapterIndex] = count
        }
        finalizedChapterCounts.addAll(measuredChapters)
        measuredChapters.forEach(paginationProgress::finalized)
        rebuildPageStartsFromCounts()
        pageCountsAreAccurate = finalizedChapterCounts.size >= chapters.size
        Timber.i(
            "Applied measured page counts. finalized=${finalizedChapterCounts.size}/${chapters.size} totalPageCount=$totalPageCount"
        )
    }

    private fun rebuildPageStartsFromCounts() {
        var runningTotal = 0
        chapters.indices.forEach { index ->
            chapterStartPageIndices[index] = runningTotal
            runningTotal += chapterPageCounts[index] ?: 1
        }
        totalPageCount = runningTotal
        rebuildChapterStartSnapshot()
    }
    private suspend fun updateAndSaveConfigurationCache() {
        val countsString = PageCountCacheCodec.encode(
            counts = chapterPageCounts,
            finalizedChapters = finalizedChapterCounts
        )
        val newCache = ConfigurationCache(
            bookId = bookId,
            configHash = currentConfigHash,
            chapterPageCounts = countsString
        )
        bookCacheDao.insertConfigurationCache(newCache)

        bookCacheDao.cleanupOldConfigurations(bookId)
        bookCacheDao.cleanupOldPageCaches(bookId)

        if (finalizedChapterCounts.size >= chapters.size) {
            pageCountsAreAccurate = true
            reportFinalCounts()
        }
    }

    private fun rebuildChapterStartSnapshot() {
        chapterStartSnapshot = IntArray(chapters.size) { index ->
            chapterStartPageIndices[index] ?: 0
        }
    }

    // Decoding and file CRCs must stay off the main dispatcher.
    private suspend fun loadCachedSpinePages(chapter: EpubChapter, spineIndex: Int): List<Page>? =
        withContext(Dispatchers.IO) {
            val cachedPages = bookCacheDao.getPageCache(bookId, currentConfigHash, spineIndex) ?: run {
                Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                    "page_cache_lookup result=miss chapter=$spineIndex configHash=$currentConfigHash"
                )
                return@withContext null
            }
            val expectedContentVersion = chapterContentVersion(chapter, extractionBasePath)
            val isCompatible = cachedPages.processingVersion == LATEST_PROCESSING_VERSION &&
                cachedPages.pageCacheVersion == LATEST_PAGE_CACHE_VERSION &&
                cachedPages.contentVersion == expectedContentVersion

            if (!isCompatible) {
                Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                    "page_cache_lookup result=stale chapter=$spineIndex " +
                        "cachedProcessing=${cachedPages.processingVersion} expectedProcessing=$LATEST_PROCESSING_VERSION " +
                        "cachedPageCache=${cachedPages.pageCacheVersion} expectedPageCache=$LATEST_PAGE_CACHE_VERSION " +
                        "cachedContent=${cachedPages.contentVersion} expectedContent=$expectedContentVersion"
                )
                Timber.d("Page cache stale for chapter $spineIndex. Ignoring cached pages.")
                return@withContext null
            }

            try {
                val pages = pageProto.decodeFromByteArray<List<Page>>(cachedPages.pagesProto)
                if (pages.size != cachedPages.pageCount) {
                    Timber.w("Page cache count mismatch for chapter $spineIndex. Ignoring cached pages.")
                    null
                } else {
                    applyPageRuntimeIndexes(spineIndex, pages)
                    updatePageCountsOnMain(spineIndex, pages.size)
                    pageCache.put(spineIndex, pages)
                    Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                        "page_cache_lookup result=hit chapter=$spineIndex configHash=$currentConfigHash " +
                            pages.readerPagesLinkDiagSummary()
                    )
                    Timber.i("Page cache HIT for chapter $spineIndex. Loaded ${pages.size} measured pages.")
                    pages
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to deserialize page cache for chapter $spineIndex")
                null
            }
        }

    private suspend fun savePageCache(chapter: EpubChapter, spineIndex: Int, pages: List<Page>) {
        // Once accurate pages exist, finish their atomic persistence even if the reader closes.
        // Otherwise screen-scope cancellation makes a warm cache depend on close timing.
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                    "page_cache_save chapter=$spineIndex configHash=$currentConfigHash " +
                        pages.readerPagesLinkDiagSummary()
                )
                val pageIndexEntries = buildPersistentPageIndexEntries(spineIndex, pages)
                val cacheEntry = PageCacheEntry(
                    bookId = bookId,
                    configHash = currentConfigHash,
                    chapterIndex = spineIndex,
                    processingVersion = LATEST_PROCESSING_VERSION,
                    pageCacheVersion = LATEST_PAGE_CACHE_VERSION,
                    contentVersion = chapterContentVersion(chapter, extractionBasePath),
                    pageCount = pages.size,
                    pagesProto = pageProto.encodeToByteArray(pages)
                )
                bookCacheDao.insertPageCache(cacheEntry, pageIndexEntries)
                Timber.d("Saved measured page cache for chapter $spineIndex (${pages.size} pages).")
            } catch (e: Exception) {
                Timber.e(e, "Failed to persist page cache for chapter $spineIndex")
            }
        }
    }

    private fun getAllBlocks(blocks: List<ContentBlock>): List<ContentBlock> {
        return blocks.flatMap { block ->
            when (block) {
                is WrappingContentBlock -> listOf(block, block.floatedImage) + getAllBlocks(block.paragraphsToWrap)
                is FlexContainerBlock -> listOf(block) + getAllBlocks(block.children)
                is TableBlock -> listOf(block) + block.rows.flatten().flatMap { getAllBlocks(it.content) }
                else -> listOf(block)
            }
        }
    }

    private fun applyPageRuntimeIndexes(spineIndex: Int, pages: List<Page>) {
        val characterIndex = mutableListOf<PageCharacterRange>()
        val textRangeIndex = mutableListOf<TextRangeIndex>()
        val navigationEntries = mutableListOf<PageNavigationEntry>()
        val anchorPageMap = linkedMapOf<String, Int>()
        val cumulativeCharsPerPage = mutableListOf<Long>()
        var runningTotalChars = 0L

        pages.forEachIndexed { pageInChapterIndex, page ->
            val allBlocksOnPage = getAllBlocks(page.content)
            val allTextBlocksOnPage = getAllTextBlocks(page.content)
            val anchors = allBlocksOnPage.flatMap { findAllIds(it) }.toSet()
            anchors.forEach { anchorPageMap.putIfAbsent(it, pageInChapterIndex) }

            allTextBlocksOnPage.forEach { block ->
                if (block.cfi != null && block.startCharOffsetInSource >= 0 && block.content.isNotEmpty()) {
                    val startOffset = block.startCharOffsetInSource
                    val endOffset = startOffset + block.content.text.length
                    characterIndex.add(
                        PageCharacterRange(
                            pageInChapter = pageInChapterIndex,
                            cfi = block.cfi!!,
                            startOffset = startOffset,
                            endOffset = endOffset
                        )
                    )
                    textRangeIndex.add(
                        TextRangeIndex(
                            pageInChapter = pageInChapterIndex,
                            blockIndex = block.blockIndex,
                            startOffset = startOffset,
                            endOffset = endOffset
                        )
                    )
                }
            }

            val firstTextBlock = allTextBlocksOnPage.firstOrNull { it.content.text.isNotBlank() }
                ?: allTextBlocksOnPage.firstOrNull()
            val firstBlock = allBlocksOnPage.firstOrNull()
            val blockIndices = allBlocksOnPage.map { it.blockIndex }
            navigationEntries.add(
                PageNavigationEntry(
                    pageInChapter = pageInChapterIndex,
                    firstBlockIndex = blockIndices.minOrNull() ?: firstBlock?.blockIndex ?: -1,
                    lastBlockIndex = blockIndices.maxOrNull() ?: firstBlock?.blockIndex ?: -1,
                    firstTextBlockIndex = firstTextBlock?.blockIndex,
                    firstTextCharOffset = firstTextBlock?.startCharOffsetInSource ?: 0,
                    firstTextEndOffset = firstTextBlock?.let { it.startCharOffsetInSource + it.content.text.length } ?: 0,
                    firstCfi = firstTextBlock?.cfi ?: firstBlock?.cfi,
                    anchors = anchors
                )
            )

            runningTotalChars += allTextBlocksOnPage.sumOf { it.content.text.length.toLong() }
            cumulativeCharsPerPage.add(runningTotalChars)
        }

        chapterCharacterIndex[spineIndex] = characterIndex
        chapterTextRangeIndex[spineIndex] = textRangeIndex
        chapterPageNavigationIndex[spineIndex] = navigationEntries
        chapterAnchorPageIndex[spineIndex] = anchorPageMap
        chapterCumulativeChars[spineIndex] = cumulativeCharsPerPage
    }

    private fun buildPersistentPageIndexEntries(spineIndex: Int, pages: List<Page>): List<PageIndexEntry> {
        val entries = chapterPageNavigationIndex[spineIndex] ?: run {
            applyPageRuntimeIndexes(spineIndex, pages)
            chapterPageNavigationIndex[spineIndex].orEmpty()
        }

        return entries.map { entry ->
            PageIndexEntry(
                bookId = bookId,
                configHash = currentConfigHash,
                chapterIndex = spineIndex,
                pageInChapter = entry.pageInChapter,
                firstBlockIndex = entry.firstBlockIndex,
                lastBlockIndex = entry.lastBlockIndex,
                firstTextBlockIndex = entry.firstTextBlockIndex,
                firstTextCharOffset = entry.firstTextCharOffset,
                firstTextEndOffset = entry.firstTextEndOffset,
                firstCfi = entry.firstCfi,
                anchors = entry.anchors.sorted().joinToString(PAGE_INDEX_ANCHOR_SEPARATOR)
            )
        }
    }

    private suspend fun updatePageCountsOnMain(spineIndex: Int, actualPageCount: Int) {
        withContext(Dispatchers.Main) {
            if (isDisposed()) return@withContext
            if (chapterPageCounts[spineIndex] != actualPageCount) {
                updatePageCounts(spineIndex, actualPageCount)
            } else if (finalizedChapterCounts.add(spineIndex)) {
                countWrites.changed(finalizedChapterCounts.size == chapters.size)
            }
            spreads.finished(spineIndex)
            paginationProgress.finalized(spineIndex)
            generation++
        }
    }

    /**
     * Paginates [chapterIndex] unless it is already cached, pinned off the caller's dispatcher.
     *
     * Pagination is the heaviest work the reader does: every block is laid out, and a table whose
     * row overruns its page runs a split search that re-lays out cell text. Callers include
     * main-thread coroutines (the TTS/media-overlay entry points are launched from
     * `rememberCoroutineScope()`), so the pin lives here rather than in each of them: a caller's
     * dispatcher must not be able to put a whole chapter's layout on the main thread. Same contract
     * as the parse pipeline in [getSpineBlocks] (see BookPaginatorThreadingTest).
     */
    internal suspend fun ensureSpineItemPaginated(spineIndex: Int): List<Page>? =
        withContext(Dispatchers.IO) {
            coroutineContext.ensureActive()
            if (isDisposed()) return@withContext null
            if (spineIndex !in chapters.indices) {
                Timber.w("ensureSpineItemPaginated: Ignoring invalid spine index $spineIndex.")
                return@withContext null
            }

            pageCache[spineIndex]?.let {
                Timber.tag(TAG_STABLE_PAGE_NAV)
                    .d("ensure_chapter hit_memory chapter=$spineIndex pages=${it.size}")
                return@withContext it
            }

            val lock = chapterPaginationLocks.computeIfAbsent(spineIndex) { Mutex() }
            lock.withLock {
                pageCache[spineIndex]?.also {
                    Timber.tag(TAG_STABLE_PAGE_NAV)
                        .d("ensure_chapter hit_after_wait chapter=$spineIndex pages=${it.size}")
                } ?: run {
                    Timber.tag(TAG_STABLE_PAGE_NAV)
                        .d("ensure_chapter paginate chapter=$spineIndex finalized=${spineIndex in finalizedChapterCounts}")
                    paginateSpineItem(spineIndex)
                }
            }
        }

    private suspend fun getCachedSpineBlocks(chapter: EpubChapter, spineIndex: Int): List<ContentBlock> {
        blockCache[spineIndex]?.let {
            Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                "content_l2_cache_hit chapter=$spineIndex " + it.readerContentLinkDiagSummary()
            )
            return it
        }

        val lock = chapterBlockLocks.computeIfAbsent(spineIndex) { Mutex() }
        return lock.withLock {
            blockCache[spineIndex]?.also {
                Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                    "content_l2_cache_hit_after_wait chapter=$spineIndex " + it.readerContentLinkDiagSummary()
                )
            } ?: run {
                Timber.d("getCachedSpineBlocks: L2 Cache MISS for chapter $spineIndex. Loading from DB.")
                getSpineBlocks(chapter, spineIndex).also { blocks ->
                    blockCache.put(spineIndex, blocks)
                }
            }
        }
    }

    private suspend fun ensureStableSpineStart(spineIndex: Int): Int? {
        Timber.tag(TAG_STABLE_PAGE_NAV).d(
            "stable_start request chapter=$spineIndex countsAccurate=$pageCountsAreAccurate finalized=${spineIndex in finalizedChapterCounts}"
        )
        return resolveStableChapterStartPage(
            chapterIndex = spineIndex,
            chapterCount = chapters.size,
            chapterStartPage = { chapterStartPageIndices[it] }
        )
    }

    suspend fun findStableSpineStartPage(spineIndex: Int): Int? = withContext(Dispatchers.IO) {
        val stableStart = ensureStableSpineStart(spineIndex) ?: return@withContext null
        val targetPages = ensureSpineItemPaginated(spineIndex) ?: return@withContext null
        Timber.tag(TAG_STABLE_PAGE_NAV).d(
            "stable_chapter_start resolved chapter=$spineIndex page=$stableStart targetPages=${targetPages.size}"
        )
        stableStart.takeIf { targetPages.isNotEmpty() }
    }

    suspend fun findStablePageForLocator(locator: Locator): Int? = withContext(Dispatchers.IO) {
        val targetChapterIndex = locator.chapterIndex
        Timber.tag("POS_DIAG").d("findStablePageForLocator: Searching for $locator")
        Timber.tag(TAG_STABLE_PAGE_NAV).d("stable_locator request locator=$locator")

        val chapterPages = ensureSpineItemPaginated(targetChapterIndex)
        val chapterStartPage = ensureStableSpineStart(targetChapterIndex)

        Timber.tag("POS_DIAG").d(
            "findStablePageForLocator: targetChapterIndex=$targetChapterIndex, stableStart=$chapterStartPage, chapterPages.size=${chapterPages?.size}"
        )

        if (chapterPages.isNullOrEmpty() || chapterStartPage == null) {
            Timber.e("Stable locator navigation failed: Could not stabilize target chapter $targetChapterIndex.")
            return@withContext null
        }

        val pageInChapter = findPageInChapterForLocator(locator, chapterPages) ?: run {
            Timber.tag("POS_DIAG").e("findStablePageForLocator: FAILED to resolve locator in chapter $targetChapterIndex")
            return@withContext null
        }

        val finalPageIndex = chapterStartPage + pageInChapter
        Timber.tag("POS_DIAG").i("findStablePageForLocator: FOUND absolute page $finalPageIndex")
        Timber.tag(TAG_STABLE_PAGE_NAV).d(
            "stable_locator resolved locator=$locator page=$finalPageIndex chapterStart=$chapterStartPage pageInChapter=$pageInChapter"
        )
        finalPageIndex
    }

    suspend fun findStablePageForImageSource(
        chapterIndex: Int,
        sourcePath: String,
        elementId: String?,
        ordinalInChapter: Int
    ): Pair<Int, Locator>? = withContext(Dispatchers.IO) {
        val chapter = chapters.getOrNull(chapterIndex) ?: return@withContext null
        val imageBlocks = getAllBlocks(getCachedSpineBlocks(chapter, chapterIndex))
            .filterIsInstance<ImageBlock>()
        if (imageBlocks.isEmpty()) return@withContext null

        val normalizedSource = sourcePath.normalizedImageSourceForNavigation()
        val normalizedFileName = normalizedSource.substringAfterLast('/')
        val matchingBySource = imageBlocks.filter { block ->
            val normalizedBlockPath = block.path.normalizedImageSourceForNavigation()
            normalizedBlockPath == normalizedSource ||
                normalizedBlockPath.endsWith("/$normalizedFileName") ||
                normalizedSource.endsWith("/${normalizedBlockPath.substringAfterLast('/')}")
        }
        val targetBlock = elementId
            ?.takeIf { it.isNotBlank() }
            ?.let { id -> imageBlocks.firstOrNull { it.elementId == id } }
            ?: matchingBySource.getOrNull(ordinalInChapter.coerceAtLeast(0))
            ?: matchingBySource.firstOrNull()
            ?: return@withContext null

        val locator = Locator(
            chapterIndex = chapterIndex,
            blockIndex = targetBlock.blockIndex,
            charOffset = 0
        )
        val targetPage = findStablePageForLocator(locator)
            ?: findStableSpineStartPage(chapterIndex)
            ?: return@withContext null
        targetPage to locator
    }

    /** Unknown while layout is unavailable. Only confirmed blank pages may hold speech. */
    internal suspend fun speechOnPage(page: Int): Boolean? {
        val chapter = findChapterIndexForPage(page) ?: return null
        val pages = ensureSpineItemPaginated(chapter) ?: return null
        val start = chapterStartPageIndices[chapter] ?: return null
        val content = pages.getOrNull(page - start)?.content ?: return null
        return flattenTextContentBlocksForNavigation(content).any { it.cfi != null && it.content.isNotBlank() }
    }

    private fun processingInput(serializableChapters: List<SerializableEpubChapter>) = BookProcessingInput(
            chapters = serializableChapters, sourceSpine = sourceSpine, dark = isDarkTheme,
            userAgentStylesheet = userAgentStylesheet, bookLanguage = bookLanguage,
            bookCss = bookCss,
            baseFontSizeSp = textStyle.fontSize.value,
            density = density.density,
            constraintsMaxWidth = constraints.maxWidth,
            constraintsMaxHeight = constraints.maxHeight,
            fontFaces = expandedAllFontFaces,
            styleConfigHash = currentConfigHash,
            bookReplacementPreferencesJson = ReaderBookReplacementPreferencesJson.encode(
                bookReplacementPreferences.scopedToFile(bookReplacementFileId),
            ),
            bookReplacementFileId = bookReplacementFileId.orEmpty()
        )

    internal fun changesSpeech(masks: Set<SpeechMask>) = masks.any { it.changes(constraints, isDarkTheme) }

    internal val layoutSources by lazy {
        sourceSpine?.takeIf { it.matches(chapters) }?.let {
            io.github.fpqc.doxa.paginatedreader.data.LayoutSources(
                context.cacheDir, bookId, processingInput(emptyList()), java.io.File(extractionBasePath)
            )
        }
    }

    private fun enqueueBookProcessingWork() {
        if (isDisposed()) return
        val serializableChapters = chapters.map {
            SerializableEpubChapter(
                htmlContent = it.htmlContent,
                title = it.title,
                absPath = it.absPath,
                htmlFilePath = it.htmlFilePath,
                textLength = it.plainTextCharacterCount(), textHash = it.plainTextContent.hashCode()
            )
        }

        if (isDisposed()) return
        BookProcessingWorker.enqueue(
            context = context,
            bookId = bookId,
            extractionBasePath = extractionBasePath,
            estimatedTotalPages = totalPageCount,
            processingInput = processingInput(serializableChapters),
            startChapterIndex = initialChapterToPaginate
        )
    }

    private fun measurementProvider() = SuspendingAndroidBlockMeasurementProvider(
            textMeasurer = textMeasurer,
            constraints = constraints,
            textStyle = textStyle,
            density = density,
            imageSizeMultiplier = imageSizeMultiplier,
            hideImages = hideImages
        )

    /** Bind the actual displayed pages, including Room hits. Never measure a second layout. */
    internal suspend fun prepareSourceBook(): IndexedBook? = withContext(Dispatchers.IO) {
        val spine = sourceSpine ?: return@withContext null
        if (isDisposed() || isLoading || !spine.matches(chapters)) return@withContext null
        val store = SourceArtifacts(context.cacheDir, bookId, processingInput(emptyList()))
        store.complete(spine, java.io.File(extractionBasePath), current = {
            !isDisposed() && bookCacheDao.getProcessedBook(bookId)?.processingVersion == LATEST_PROCESSING_VERSION
        }, verifyLayout = true, workers = 3) { file, _ -> ensureSpineItemPaginated(file.index) }
    }

    private suspend fun getSpineBlocks(
        chapter: EpubChapter, spineIndex: Int
    ): List<ContentBlock> {
        Timber.d("BookPaginator: getSpineBlocks($spineIndex). Using stored textStyle: FontSize=${textStyle.fontSize}, LineHeight=${textStyle.lineHeight}")
        val styler = ContentStyler(
            baseTextStyle = textStyle,
            fontFamilyMap = fontFamilyMap,
            density = density,
            isDarkTheme = isDarkTheme,
            themeBackgroundColor = themeBackgroundColor,
            themeTextColor = themeTextColor,
            chapterAbsPath = chapter.absPath,
            extractionBasePath = extractionBasePath,
            typography = typography,
            adaptThemeColors = false
        )

        bookCacheDao.getProcessedChapter(bookId, spineIndex, currentConfigHash)?.let { cachedChapter ->
            if (cachedChapter.contentBlocksProto.isNotEmpty()) {
                try {
                    val semanticBlocks = proto.decodeFromByteArray<List<SemanticBlock>>(cachedChapter.contentBlocksProto)
                    Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                        "semantic_cache_hit chapter=$spineIndex configHash=$currentConfigHash " +
                            semanticBlocks.readerSemanticLinkDiagSummary()
                    )

                    val isCacheEmpty = semanticBlocks.isEmpty()
                    val isLazyChapter = chapter.htmlContent.isEmpty()

                    var shouldIgnoreCache = false
                    if (isCacheEmpty && isLazyChapter) {
                        val file = java.io.File(extractionBasePath, chapter.contentFilePath())
                        if (file.exists() && file.length() > 0) {
                            Timber.tag("ReflowPaginationDiag").w("getSpineBlocks: Cache HIT but empty for lazy chapter $spineIndex. Backing file exists (${file.length()} bytes). Ignoring cache.")
                            shouldIgnoreCache = true
                        }
                    }

                    if (!shouldIgnoreCache) {
                        Timber.d("getSpineBlocks: Cache HIT for chapter $spineIndex in DATABASE.")
                        Timber.tag("HtmlImportDebug").w(
                            "paginator_semantic_cache_hit bookId=$bookId chapter=$spineIndex blocks=${semanticBlocks.size} " +
                                "lazyChapter=${chapter.htmlContent.isEmpty()} configHash=$currentConfigHash"
                        )
                        val styledBlocks = if (sourceSpine != null) styler.styleSource(semanticBlocks) else styler.style(semanticBlocks)
                        Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                            "content_from_semantic_cache chapter=$spineIndex configHash=$currentConfigHash " +
                                styledBlocks.readerContentLinkDiagSummary()
                        )
                        return styledBlocks
                    }
                } catch (e: Exception) {
                    Timber.e(e, "Failed to deserialize/style chapter $spineIndex from DB. Reprocessing for this session.")
                }
            } else {
                Timber.d("getSpineBlocks: Cached chapter $spineIndex had no semantic payload. Reprocessing.")
            }
        }

        Timber.d("getSpineBlocks: Cache MISS for chapter $spineIndex. Parsing to Semantic IR.")
        Timber.tag("HtmlImportDebug").d(
            "paginator_cache_miss bookId=$bookId chapter=$spineIndex chapterAbsPath=${chapter.absPath} " +
                "htmlContentChars=${chapter.htmlContent.length} extractionBasePath=$extractionBasePath"
        )

        // The HTML/CSS parsing and semantic conversion below is heavily CPU-bound. This function
        // is reachable from UI-dispatcher coroutines, so pin the work to the default dispatcher
        // pool to keep the main thread responsive (the ANR traces showed jsoup parsing running
        // inside Choreographer frames).
        val styledBlocks = withContext(Dispatchers.Default) {
            var htmlToParse = chapter.htmlContent
            if (htmlToParse.isEmpty()) {
                val file = java.io.File(extractionBasePath, chapter.contentFilePath())
                if (file.exists()) {
                    Timber.tag("ReflowPaginationDiag").d("getSpineBlocks: Lazy loading content from disk for chapter $spineIndex: ${file.name} (${file.length()} bytes)")
                    try {
                        htmlToParse = file.readText()
                        val lazyHtmlHasProductEzoic = htmlToParse.contains("productEzoicAds", ignoreCase = true)
                        Timber.tag("HtmlImportDebug").d(
                            "paginator_lazy_html_loaded bookId=$bookId chapter=$spineIndex file=${file.absolutePath} " +
                                "fileBytes=${file.length()} htmlChars=${htmlToParse.length} productEzoic=$lazyHtmlHasProductEzoic"
                        )
                    } catch (e: Exception) {
                        Timber.tag("ReflowPaginationDiag").e(e, "Failed to read lazy HTML file")
                    }
                } else {
                    Timber.tag("ReflowPaginationDiag").w("getSpineBlocks: htmlContent is empty and file not found: ${file.absolutePath}")
                }
            }

            val txtTraceContainsPreWrap = htmlToParse.contains("white-space: pre-wrap") || htmlToParse.contains("white-space:pre-wrap")
            val txtTraceContainsAlbumMarker = htmlToParse.contains("===========CD 1=============")
            Timber.tag(TxtFormatTraceTag).d(
                "event=android_paginator_html_input bookId=$bookId chapter=$spineIndex title=${chapter.title.txtFormatTracePreview()} " +
                    "htmlChars=${htmlToParse.length} newlines=${htmlToParse.count { it == '\n' }} " +
                    "plainChars=${chapter.plainTextCharacterCount()} containsPreWrap=$txtTraceContainsPreWrap " +
                    "containsAlbumMarker=$txtTraceContainsAlbumMarker preview=${htmlToParse.txtFormatTracePreview()}"
            )
            val document = Jsoup.parse(htmlToParse, chapter.absPath)
            document.outputSettings().prettyPrint(false)
            val htmlInputHasProductEzoic = htmlToParse.contains("productEzoicAds", ignoreCase = true)
            val parsedBlockedNodeCount = document.select("script, style, noscript, template").size
            val parsedBodyTextHasProductEzoic = document.body().text().contains("productEzoicAds", ignoreCase = true)
            Timber.tag("HtmlImportDebug").d(
                "paginator_jsoup_parsed bookId=$bookId chapter=$spineIndex htmlChars=${htmlToParse.length} " +
                    "scriptNodes=$parsedBlockedNodeCount bodyTextHasProductEzoic=$parsedBodyTextHasProductEzoic " +
                    "htmlHasProductEzoic=$htmlInputHasProductEzoic"
            )
            Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                "html_parse_input chapter=$spineIndex htmlChars=${htmlToParse.length} " +
                    document.readerHtmlLinkDiagSummary()
            )
            val mathElements = document.select("math")
            val svgResults = mutableMapOf<String, String>()

            if (mathElements.isNotEmpty()) {
                mathElements.forEachIndexed { i, element ->
                    val uniqueId = "math-ch${spineIndex}-eq${i}"
                    val altText = element.attr("alttext").ifBlank { "Equation" }
                    val placeholder = Element("math-placeholder").attr("id", uniqueId)

                    when (val result = mathMLRenderer.render(element.outerHtml(), altText)) {
                        is RenderResult.Success -> svgResults[uniqueId] = result.svg
                        is RenderResult.Failure -> placeholder.attr("alttext", result.altText)
                    }
                    element.replaceWith(placeholder)
                }
            }
            applyBookReplacementsToHtmlDocument(
                document = document,
                preferences = bookReplacementPreferences,
                fileId = bookReplacementFileId,
            )
            val processedHtml = document.outerHtml()

            val media = if (sourceSpine != null) SourceMedia() else null
            val dark = sourceSpine != null && isDarkTheme
            var parsingCssRules = OptimizedCssRules()
            val uaResult = CssParser.parse(cssContent = userAgentStylesheet, cssPath = null, baseFontSizeSp = textStyle.fontSize.value, density = density.density, constraints = constraints, isDarkTheme = dark, adaptThemeColors = false, media = media)
            parsingCssRules = parsingCssRules.merge(uaResult.rules)
            bookCss.forEach { (path, content) ->
                val bookCssResult = CssParser.parse(cssContent = content, cssPath = path, baseFontSizeSp = textStyle.fontSize.value, density = density.density, constraints = constraints, isDarkTheme = dark, adaptThemeColors = false, media = media)
                parsingCssRules = parsingCssRules.merge(bookCssResult.rules)
            }

            val txtTraceProcessedHasInlinePreWrap = processedHtml.contains("white-space: pre-wrap !important")
            Timber.tag(TxtFormatTraceTag).d(
                "event=android_paginator_processed_html bookId=$bookId chapter=$spineIndex " +
                    "htmlChars=${processedHtml.length} newlines=${processedHtml.count { it == '\n' }} " +
                    "containsInlinePreWrap=$txtTraceProcessedHasInlinePreWrap " +
                    "containsAlbumMarker=${processedHtml.contains("===========CD 1=============")} " +
                    "preview=${processedHtml.txtFormatTracePreview()}"
            )

            val semanticBlocks = androidHtmlToSemanticBlocks(
                html = processedHtml, bookLanguage = bookLanguage,
                cssRules = parsingCssRules,
                textStyle = textStyle.copy(color = Color.Black),
                chapterAbsPath = chapter.absPath,
                extractionBasePath = extractionBasePath,
                density = density,
                fontFamilyMap = fontFamilyMap,
                constraints = constraints,
                mathSvgCache = svgResults,
                adaptThemeColors = false, media = media, dark = dark,
                work = if (sourceSpine != null) HtmlWork(SOURCE_WORK_BUDGET, sourceWorkers()) else null
            )
            Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                "semantic_parse_result chapter=$spineIndex " +
                    semanticBlocks.readerSemanticLinkDiagSummary()
            )
            val firstTxtSemantic = semanticBlocks.filterIsInstance<SemanticTextBlock>()
                .firstOrNull { it.text.contains("===========CD 1=============") || it.text.contains("[ID]") }
            Timber.tag(TxtFormatTraceTag).d(
                "event=android_paginator_semantic_result bookId=$bookId chapter=$spineIndex " +
                    "textBlocks=${semanticBlocks.filterIsInstance<SemanticTextBlock>().size} " +
                    "firstTxtChars=${firstTxtSemantic?.text?.length ?: 0} " +
                    "firstTxtNewlines=${firstTxtSemantic?.text?.count { it == '\n' } ?: 0} " +
                    "firstTxtHasRepeatedSpaces=${firstTxtSemantic?.text?.let { Regex(" {2,}").containsMatchIn(it) } == true} " +
                    "preview=${firstTxtSemantic?.text.orEmpty().txtFormatTracePreview()}"
            )

            withContext(NonCancellable + Dispatchers.IO) {
                try {
                    val protoBytes = proto.encodeToByteArray(semanticBlocks)
                    val newCacheEntry = ProcessedChapter(bookId, spineIndex, protoBytes, chapterPageCounts[spineIndex] ?: 0, currentConfigHash)
                    bookCacheDao.insertProcessedChapters(listOf(newCacheEntry))
                    Timber.i("Successfully cached SEMANTIC content for chapter $spineIndex.")
                } catch (e: Exception) {
                    Timber.e(e, "Failed to serialize and cache on-demand semantic chapter $spineIndex")
                }
            }

            if (sourceSpine != null) styler.styleSource(semanticBlocks) else styler.style(semanticBlocks)
        }
        Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
            "content_parse_result chapter=$spineIndex " +
                styledBlocks.readerContentLinkDiagSummary()
        )
        return styledBlocks
    }

    internal suspend fun getFlowBlocksForSpineItem(spineIndex: Int): List<ContentBlock>? = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        if (isDisposed()) return@withContext null
        val chapter = chapters.getOrNull(spineIndex) ?: return@withContext null
        val startMs = System.currentTimeMillis()
        val memoryHit = blockCache[spineIndex] != null
        Timber.tag(NATIVE_VERTICAL_LOAD_LOG_TAG).d(
            "flow_blocks_start chapter=$spineIndex memoryHit=$memoryHit"
        )
        try {
            getCachedSpineBlocks(chapter, spineIndex).also { blocks ->
                Timber.tag(NATIVE_VERTICAL_LOAD_LOG_TAG).d(
                    "flow_blocks_done chapter=$spineIndex blocks=${blocks.size} memoryHit=$memoryHit durationMs=${System.currentTimeMillis() - startMs}"
                )
            }
        } catch (e: CancellationException) {
            Timber.tag(NATIVE_VERTICAL_LOAD_LOG_TAG).d(
                "flow_blocks_cancelled chapter=$spineIndex memoryHit=$memoryHit durationMs=${System.currentTimeMillis() - startMs}"
            )
            throw e
        } catch (e: Exception) {
            Timber.tag(NATIVE_VERTICAL_LOAD_LOG_TAG).e(
                e,
                "flow_blocks_error chapter=$spineIndex memoryHit=$memoryHit durationMs=${System.currentTimeMillis() - startMs}"
            )
            throw e
        }
    }

    private fun startPaginationWorker(): Job = paginatorScope.launch(Dispatchers.IO) {
        Timber.i("Pagination worker started.")
        while (isActive) {
            var request: PaginationRequest? = null
            try {
                request = paginationQueue.poll(250, TimeUnit.MILLISECONDS) ?: continue
                if (request.priority >= PRIORITY_LOW && browsing.value) {
                    paginationQueue.offer(request)
                    request = null
                    kotlinx.coroutines.withTimeoutOrNull(120L) { browsing.first { !it } }
                    continue
                }
                val spineIndex = request.spineIndex
                Timber.d("Worker: Took chapter $spineIndex from queue with priority ${request.priority}.")

                if (pageCache[spineIndex] != null) {
                    Timber.d("Worker: Chapter $spineIndex is already in cache, skipping.")
                    continue
                }

                if (!chaptersBeingProcessed.add(spineIndex)) {
                    Timber.w("Worker: Chapter $spineIndex is already being processed, skipping.")
                    continue
                }

                Timber.i("Worker: Starting pagination for chapter $spineIndex.")
                val pages = ensureSpineItemPaginated(spineIndex)

                if (pages != null) {
                    Timber.i("Worker: Successfully finished pagination for chapter $spineIndex.")
                    navigationCallbacks.remove(spineIndex)?.forEach { callback ->
                        Timber.d("Worker: Fulfilling navigation callback for chapter $spineIndex.")
                        callback(pages)
                    }
                } else {
                    Timber.e("Worker: Pagination for chapter $spineIndex resulted in null.")
                }
            } catch (e: CancellationException) {
                Timber.i("Pagination worker cancelled. Shutting down.")
                throw e
            } catch (_: InterruptedException) {
                Timber.i("Pagination worker interrupted. Shutting down.")
                Thread.currentThread().interrupt()
                break
            } catch (e: Exception) {
                Timber.e(e, "Error in pagination worker for chapter ${request?.spineIndex}")
            } finally {
                request?.let {
                    chaptersBeingProcessed.remove(it.spineIndex)
                    // A failed file must not strand the user behind a loading indicator.
                    if (initialWorkScheduled && paginationQueue.isEmpty()) preparingPageCounts = false
                    reportFinalCounts()
                    Timber.d("Worker: Chapter ${it.spineIndex} removed from processing set.")
                }
                yield()
            }
        }
        Timber.i("Pagination worker stopped.")
    }

    override fun onUserScrolledTo(pageIndex: Int) {
        findChapterIndexForPage(pageIndex)?.let {
            if (it != currentUserChapterIndex.value) {
                Timber.d("User location updated to chapter $it")
                currentUserChapterIndex.value = it
            }
        }
    }

    private fun updatePageCounts(spineIndex: Int, actualPageCount: Int, provisional: Boolean = false) {
        val estimatedPageCount = chapterPageCounts[spineIndex] ?: actualPageCount
        val difference = actualPageCount - estimatedPageCount

        if (difference == 0) return

        // Update the specific chapter
        chapterPageCounts[spineIndex] = actualPageCount

        synchronized(this) {
            spreads.correct(spineIndex, difference)
            totalPageCount += difference

            // Shift all SUBSEQUENT chapters
            for (i in (spineIndex + 1) until chapters.size) {
                chapterStartPageIndices[i] = (chapterStartPageIndices[i] ?: 0) + difference
            }
            rebuildChapterStartSnapshot()

            val currentUserChapter = currentUserChapterIndex.value
            val shouldShiftCurrentPage = spineIndex < currentUserChapter
            Timber.tag(TAG_STABLE_PAGE_NAV).d(
                "page_count_update chapter=$spineIndex estimated=$estimatedPageCount actual=$actualPageCount diff=$difference currentUserChapter=$currentUserChapter shiftCurrent=$shouldShiftCurrentPage total=$totalPageCount"
            )
            if (shouldShiftCurrentPage && !spreads.active) {
                val emitted = pageShiftRequest.tryEmit(difference)
                Timber.tag(TAG_STABLE_PAGE_NAV).d(
                    "page_shift_emit chapter=$spineIndex diff=$difference currentUserChapter=$currentUserChapter emitted=$emitted"
                )
            }
        }

        if (!provisional && !pageCountsAreAccurate) {
            if (finalizedChapterCounts.add(spineIndex)) {
                countWrites.changed(finalizedChapterCounts.size == chapters.size)
            }
        }

        Timber.i("Correction: Ch $spineIndex | Est: $estimatedPageCount -> Act: $actualPageCount | Diff: $difference | Total: $totalPageCount")
    }

    override fun getActiveAnchorForPage(pageIndex: Int, tocAnchors: List<String>): String? {
        val chapterIndex = findChapterIndexForPage(pageIndex) ?: return null
        val chapterPages = pageCache[chapterIndex] ?: return null
        val chapterStart = chapterStartPageIndices[chapterIndex] ?: 0
        val currentPageInChapter = pageIndex - chapterStart

        chapterAnchorPageIndex[chapterIndex]?.let { anchorPages ->
            val anchorSet = tocAnchors.toSet()
            return anchorPages
                .filter { (anchor, anchorPage) -> anchor in anchorSet && anchorPage <= currentPageInChapter }
                .maxByOrNull { it.value }
                ?.key
        }

        var lastFoundAnchor: String? = null
        val anchorSet = tocAnchors.toSet()

        for (pIdx in 0..currentPageInChapter) {
            val page = chapterPages.getOrNull(pIdx) ?: continue
            for (block in page.content) {
                val idsInBlock = findAllIds(block)
                for (id in idsInBlock) {
                    if (anchorSet.contains(id)) {
                        lastFoundAnchor = id
                    }
                }
            }
        }
        return lastFoundAnchor
    }

    // Lazy precomposition may be cancelled. Only consult the bounded memory
    // cache here, leaving pagination requests and chapter prefetch to getPageContent.
    internal fun cachedPage(pageIndex: Int): Page? {
        if (isDisposed()) return null
        val chapter = findChapterIndexForPage(pageIndex) ?: return null
        val start = chapterStartPageIndices[chapter] ?: return null
        return pageCache[chapter]?.getOrNull(pageIndex - start) ?: opening?.takeIf { it.target.chapterIndex == chapter }?.page(pageIndex - start)
    }

    override fun getPageContent(pageIndex: Int): Page? {
        if (isDisposed()) return null
        val chapterIndex = findChapterIndexForPage(pageIndex)
        if (chapterIndex == null) {
            Timber.w("getPageContent: Could not find chapter for pageIndex $pageIndex.")
            return null
        }

        val chapterPages = pageCache[chapterIndex]
        if (chapterPages == null) cachedPage(pageIndex)?.let { return it }
        if (chapterPages != null) {
            val pageInChapterIndex = pageIndex - (chapterStartPageIndices[chapterIndex] ?: 0)
            prefetchChapters(chapterIndex)
            return chapterPages.getOrNull(pageInChapterIndex)
        } else {
            Timber.i("getPageContent: Cache MISS for page $pageIndex (Chapter $chapterIndex).")
            triggerPagination(chapterIndex, PRIORITY_HIGH)
            prefetchChapters(chapterIndex)
            return null
        }
    }

    override suspend fun getChapterTextBlocks(chapterIndex: Int): List<TextContentBlock>? {
        if (isDisposed()) return null
        val chapter = chapters.getOrNull(chapterIndex) ?: return null
        // A chapter's text is not necessarily top level: a publication that wraps its body in a
        // flex column (Exhalation does) holds every paragraph as a container child. Filtering the
        // top-level blocks found no text at all, so the highlight index was never built for those
        // chapters and nothing painted — while the sidebar still listed the highlights. Descend
        // the way the page scope does, so both sides index the same blocks.
        return getSpineBlocks(chapter, chapterIndex).extractTextBlocks()
    }

    override fun findChapterIndexForPage(pageIndex: Int): Int? {
        if (pageIndex !in 0..<totalPageCount) {
            Timber.w("findChapterIndexForPage: pageIndex $pageIndex is out of bounds (Total: $totalPageCount)."
            )
            return null
        }
        val starts = chapterStartSnapshot
        if (starts.isNotEmpty()) {
            val exactOrInsertionPoint = starts.binarySearch(pageIndex)
            val index = if (exactOrInsertionPoint >= 0) {
                exactOrInsertionPoint
            } else {
                -exactOrInsertionPoint - 2
            }
            if (index in chapters.indices) {
                return index
            }
        }

        return chapterStartPageIndices.maxByOrNull { if (it.value <= pageIndex) it.value else -1 }
            ?.takeIf { it.value <= pageIndex }?.key
    }

    override fun getCfiForPage(pageIndex: Int): String? {
        val chapterIndex = findChapterIndexForPage(pageIndex) ?: return null
        val chapterStart = chapterStartPageIndices[chapterIndex] ?: 0
        val pageInChapterIndex = pageIndex - chapterStart
        chapterPageNavigationIndex[chapterIndex]
            ?.getOrNull(pageInChapterIndex)
            ?.firstCfi
            ?.let { cfi ->
                val offset = chapterPageNavigationIndex[chapterIndex]
                    ?.getOrNull(pageInChapterIndex)
                    ?.firstTextCharOffset
                    ?: 0
                return if (offset > 0 && !cfi.contains(':')) "$cfi:$offset" else cfi
            }

        val chapterPages = pageCache[chapterIndex]
        if (chapterPages == null) {
            Timber.w("getCfiForPage: Chapter $chapterIndex not in cache for page $pageIndex.")
            return null
        }
        val pageContent = chapterPages.getOrNull(pageInChapterIndex)?.content ?: return null

        val firstTextBlock = pageContent.firstOrNull { it is TextContentBlock } as? TextContentBlock
        val firstAnyBlock = pageContent.firstOrNull()

        if (firstTextBlock != null) {
            val baseCfi = firstTextBlock.cfi ?: return null
            val offset = firstTextBlock.startCharOffsetInSource
            return if (offset > 0) "$baseCfi:$offset" else baseCfi
        } else {
            return firstAnyBlock?.cfi
        }
    }

    private suspend fun paginateSpineItem(spineIndex: Int): List<Page>? {
        coroutineContext.ensureActive()
        if (isDisposed()) return null
        pageCache[spineIndex]?.let {
            Timber.d("paginateSpineItem: L1 Cache HIT for chapter $spineIndex in MEMORY, returning cached pages.")
            Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
                "page_memory_cache_hit chapter=$spineIndex " + it.readerPagesLinkDiagSummary()
            )
            return it
        }

        val chapter = chapters.getOrNull(spineIndex) ?: run {
            Timber.e("paginateSpineItem: Chapter $spineIndex not found in chapter list.")
            return null
        }

        loadCachedSpinePages(chapter, spineIndex)?.let {
            Timber.d("paginateSpineItem: Persistent page cache HIT for chapter $spineIndex.")
            return it
        }

        val blocks = getCachedSpineBlocks(chapter, spineIndex)
        coroutineContext.ensureActive()
        if (isDisposed()) return null

        Timber.d("paginateSpineItem: Chapter $spineIndex retrieved/parsed into ${blocks.size} content blocks.")

        val measurementProvider = measurementProvider()
        paginationProgress.begin()
        val pages = paginateSpineBlocks(blocks, spineIndex, measurementProvider)
        coroutineContext.ensureActive()
        if (isDisposed()) return null
        Timber.d("paginateSpineItem: PaginatorLogic returned ${pages.size} pages for chapter $spineIndex.")
        Timber.tag(TAG_PAGINATED_LINK_DIAG).d(
            "pagination_result chapter=$spineIndex " + pages.readerPagesLinkDiagSummary()
        )

        applyPageRuntimeIndexes(spineIndex, pages)
        savePageCache(chapter, spineIndex, pages)

        updatePageCountsOnMain(spineIndex, pages.size)
        pageCache.put(spineIndex, pages)
        opening?.takeIf { it.target.chapterIndex == spineIndex }?.clear()
        if (enqueueDeferredBookProcessing.compareAndSet(true, false)) {
            enqueueBookProcessingWork()
        }
        Timber.d("paginateSpineItem: Chapter $spineIndex pages stored in L1 pageCache.")
        return pages
    }

    /**
     * Routes chapter blocks through the horizontal or vertical paginator by
     * publication writing mode. Mode switches break pages; each engine stays
     * exact for its own mode instead of one engine approximating both.
     */
    private suspend fun paginateSpineBlocks(
        blocks: List<ContentBlock>,
        spineIndex: Int,
        measurementProvider: SuspendingAndroidBlockMeasurementProvider,
    ): List<Page> {
        var consumed = 0
        suspend fun horizontal(part: List<ContentBlock>) = if (sourceSpine != null) {
            val stream = opening?.takeIf { it.target.chapterIndex == spineIndex && part.size == blocks.size && spineIndex !in finalizedChapterCounts }
            paginateSourceBlocks(part, SOURCE_WORK_BUDGET, constraints.maxHeight, measurementProvider, density,
                onPageCommitted = { page ->
                    if (stream != null && stream.append(page)) {
                        paginatorScope.launch(Dispatchers.Main) {
                            reserveOpening(spineIndex, stream.size())
                            generation++
                        }
                    }
                }) {
                paginationProgress.consumed(spineIndex, consumed + it, blocks.size)
            }
        } else paginate(part, constraints.maxHeight, measurementProvider, density)
        val segments = segmentBlocksByWritingMode(blocks, ContentBlock::isVerticalContentBlock)
        if (segments.size <= 1 && segments.firstOrNull()?.isVertical == false) {
            return horizontal(blocks)
        }
        Timber.d("paginateSpineItem: chapter $spineIndex has ${segments.size} writing-mode segments.")
        val pages = mutableListOf<Page>()
        for (segment in segments) {
            if (!segment.isVertical) {
                pages += horizontal(segment.blocks)
                consumed += segment.blocks.size
                continue
            }
            val defaultLineSpacing = defaultVerticalLineSpacing(textStyle)
            val ctx = VerticalContentMeasureContext(
                textMeasurer = textMeasurer,
                density = density,
                baseStyle = textStyle,
                pageWidthPx = constraints.maxWidth,
                pageHeightPx = constraints.maxHeight,
                imageSizeMultiplier = imageSizeMultiplier,
                hideImages = hideImages,
                defaultLineSpacing = defaultLineSpacing
            )
            pages += paginateVerticalContentBlocks(
                blocks = segment.blocks,
                ctx = ctx,
                preSplitFallback = { block -> preSplitVerticalFallback(block, measurementProvider) }
            )
            consumed += segment.blocks.size
        }
        return pages
    }

    /**
     * Fragments oversize horizontal fallback blocks (tables, lists, …) with
     * the tested horizontal splitter so each owns a fitting page segment
     * inside vertical flow.
     */
    private suspend fun preSplitVerticalFallback(
        block: ContentBlock,
        measurementProvider: SuspendingAndroidBlockMeasurementProvider
    ): List<ContentBlock> {
        val out = mutableListOf<ContentBlock>()
        val queue = ArrayDeque(listOf(block))
        var guard = 0
        while (queue.isNotEmpty() && guard++ < 64) {
            coroutineContext.ensureActive()
            val current = queue.removeFirst()
            if (measurementProvider.measure(current) <= constraints.maxHeight) {
                out += current
                continue
            }
            val split: List<ContentBlock>? = when (current) {
                is TableBlock -> measurementProvider.split(current, constraints.maxHeight)
                    ?.let { listOf(it.first, it.second) }
                is FlexContainerBlock -> measurementProvider.split(current, constraints.maxHeight)
                    ?.let { listOf(it.first, it.second) }
                is ChantScoreBlock -> measurementProvider.split(current, constraints.maxHeight)
                    ?.let { listOf(it.first, it.second) }
                is WrappingContentBlock -> measurementProvider.split(current, constraints.maxHeight)
                    ?.let { listOf(it.first) + it.second }
                else -> null
            }
            if (split.isNullOrEmpty()) {
                out += current
            } else {
                out += split.first()
                split.drop(1).asReversed().forEach { queue.addFirst(it) }
            }
        }
        out.addAll(queue)
        return out.ifEmpty { listOf(block) }
    }

    private fun triggerPagination(spineIndex: Int, priority: Int) {
        if (isDisposed() || spineIndex !in chapters.indices || pageCache[spineIndex] != null ||
            chaptersBeingProcessed.contains(spineIndex)) return

        synchronized(paginationQueue) {
            val existingRequest = paginationQueue.find { it.spineIndex == spineIndex }

            if (existingRequest != null && priority >= existingRequest.priority) return
            if (existingRequest != null) paginationQueue.remove(existingRequest)
            paginationQueue.offer(PaginationRequest(spineIndex, priority))
        }
    }

    private fun prefetchChapters(currentChapterIndex: Int) {
        if (isDisposed()) return
        for (offset in 1..2) {
            val nextChapterIndex = currentChapterIndex + offset
            if (nextChapterIndex < chapters.size) {
                triggerPagination(nextChapterIndex, PRIORITY_MEDIUM)
            }

            val prevChapterIndex = currentChapterIndex - offset
            if (prevChapterIndex >= 0) {
                triggerPagination(prevChapterIndex, PRIORITY_MEDIUM)
            }
        }
    }

    override fun getChapterPathForPage(pageIndex: Int): String? {
        val chapterIndex = findChapterIndexForPage(pageIndex)
        return chapters.getOrNull(chapterIndex ?: -1)?.absPath
    }

    override fun getPlainTextForChapter(chapterIndex: Int): String? {
        val chapter = chapters.getOrNull(chapterIndex) ?: return null
        Timber.tag("POS_DIAG").d("getPlainTextForChapter: chapterIndex=$chapterIndex, chapterTitle='${chapter.title}', hasInMemoryContent=${chapter.htmlContent.isNotEmpty()}")
        val htmlToParse = chapter.htmlContent.ifEmpty {
            try {
                val file = java.io.File(extractionBasePath, chapter.contentFilePath())
                if (file.exists()) file.readText() else ""
            } catch (_: Exception) {
                ""
            }
        }
        if (htmlToParse.isBlank()) return null
        return Jsoup.parse(htmlToParse).body().text()
    }

    suspend fun findStablePageForAnchor(chapterIndex: Int, anchor: String?): Int? = withContext(Dispatchers.IO) {
        Timber.tag("TOC_NAV_DEBUG").d("Stable precision nav request for anchor: '$anchor'")

        if (anchor.isNullOrBlank()) {
            return@withContext findStableSpineStartPage(chapterIndex)
        }

        // 1. QUICK LOOKUP: Check the Anchor Index first. The index is keyed by book + anchor id
        // only, so a repeated id elsewhere in the book (or a row cached before this chapter was
        // split) must never redirect the jump away from the chapter the caller asked for: the
        // caller's chapter is authoritative and the index supplies a block hint only.
        val indexEntry = bookCacheDao.getAnchorIndex(bookId, anchor)
            ?.takeIf { it.chapterIndex == chapterIndex && it.chapterIndex in chapters.indices }

        val (targetChapter, targetBlock) = if (indexEntry != null) {
            Timber.tag("TOC_NAV_DEBUG").i("Index HIT: Anchor '$anchor' is in Chapter ${indexEntry.chapterIndex}, Block ${indexEntry.blockIndex}")
            chapterIndex to indexEntry.blockIndex
        } else {
            Timber.tag("TOC_NAV_DEBUG").w("Index MISS: Falling back to linear scan for '$anchor' in Chapter $chapterIndex")
            chapterIndex to null
        }

        // 2. ENSURE PAGINATION: Get pages for the determined chapter
        val chapterPages = ensureSpineItemPaginated(targetChapter)
        val chapterStartPage = ensureStableSpineStart(targetChapter)

        if (chapterPages == null || chapterStartPage == null) {
            Timber.e("Anchor navigation failed: Could not stabilize target chapter $targetChapter.")
            return@withContext null
        }

        val indexedPageInChapter = targetBlock?.let { blockIndex ->
            chapterPageNavigationIndex[targetChapter]
                ?.firstOrNull { blockIndex in it.firstBlockIndex..it.lastBlockIndex }
                ?.pageInChapter
        } ?: chapterAnchorPageIndex[targetChapter]?.get(anchor)

        if (indexedPageInChapter != null) {
            val finalPage = chapterStartPage + indexedPageInChapter
            Timber.tag("TOC_NAV_DEBUG").d("Navigation resolved from page index to Absolute Page: $finalPage")
            return@withContext finalPage
        }

        // 3. FIND PAGE
        var targetPageInChapter = 0
        var found = false

        for ((pageIndex, page) in chapterPages.withIndex()) {
            val isMatch = if (targetBlock != null) {
                // Fast path: We know exactly which block we are looking for
                page.content.any { it.blockIndex == targetBlock }
            } else {
                // Slow path: Linear ID scan (fallback)
                page.content.any { containsAnchor(it, anchor) }
            }

            if (isMatch) {
                targetPageInChapter = pageIndex
                found = true
                break
            }
        }

        val finalPage = chapterStartPage + targetPageInChapter
        Timber.tag("TOC_NAV_DEBUG").d("Navigation resolved to Absolute Page: $finalPage (Found: $found)")
        finalPage
    }

    suspend fun findStableLocatorForAnchor(chapterIndex: Int, anchor: String?): Locator? = withContext(Dispatchers.IO) {
        if (anchor.isNullOrBlank()) return@withContext Locator(chapterIndex, 0, 0)

        val requestedChapter = chapters.getOrNull(chapterIndex) ?: return@withContext null
        val requestedBlocks = getCachedSpineBlocks(requestedChapter, chapterIndex)
        findLocatorForAnchorInBlocks(chapterIndex, anchor, requestedBlocks)?.let { locator ->
            return@withContext locator
        }

        // Same rule as findStablePageForAnchor: only an index row that agrees with the requested
        // chapter is a usable hint, otherwise the row is stale or belongs to a repeated id.
        val indexEntry = bookCacheDao.getAnchorIndex(bookId, anchor)
            ?.takeIf { it.chapterIndex == chapterIndex }

        findLocatorForAnchorInBlocks(chapterIndex, anchor, requestedBlocks)
            ?: indexEntry?.let { Locator(it.chapterIndex, it.blockIndex, 0) }
    }

    override fun findPageForAnchor(
        chapterIndex: Int,
        anchor: String?,
        onResult: (pageIndex: Int) -> Unit
    ) {
        if (isDisposed()) return
        paginatorScope.launch(Dispatchers.IO) {
            if (isDisposed()) return@launch
            val page = findStablePageForAnchor(chapterIndex, anchor) ?: return@launch
            withContext(Dispatchers.Main) { onResult(page) }
        }
    }

    private fun containsAnchor(block: ContentBlock, anchor: String): Boolean {
        if (block.elementId == anchor) return true

        if (block is TextContentBlock) {
            val idAnnotations = block.content.getStringAnnotations("ID", 0, block.content.length)
            if (idAnnotations.any { it.item == anchor }) return true
        }

        return when (block) {
            is FlexContainerBlock -> block.children.any { containsAnchor(it, anchor) }
            is TableBlock -> block.rows.flatten().any { cell ->
                cell.content.any { containsAnchor(it, anchor) }
            }
            is WrappingContentBlock -> {
                containsAnchor(block.floatedImage, anchor) ||
                        block.paragraphsToWrap.any { containsAnchor(it, anchor) }
            }
            else -> false
        }
    }

    private fun findAllIds(block: ContentBlock): List<String> {
        val ids = mutableListOf<String>()
        block.elementId?.let { ids.add(it) }

        if (block is TextContentBlock) {
            val idAnnotations = block.content.getStringAnnotations("ID", 0, block.content.length)
            ids.addAll(idAnnotations.map { it.item })
        }

        when (block) {
            is FlexContainerBlock -> ids.addAll(block.children.flatMap { findAllIds(it) })
            is TableBlock -> ids.addAll(block.rows.flatten().flatMap { cell -> cell.content.flatMap { findAllIds(it) } })
            is WrappingContentBlock -> {
                ids.addAll(findAllIds(block.floatedImage))
                ids.addAll(block.paragraphsToWrap.flatMap { findAllIds(it) })
            }
            else -> {}
        }
        return ids
    }

    override fun navigateToHref(
        currentChapterAbsPath: String,
        href: String,
        onNavigationComplete: (pageIndex: Int) -> Unit
    ) {
        if (isDisposed()) return
        paginatorScope.launch(Dispatchers.IO) {
            if (isDisposed()) return@launch
            val targetPage = findStablePageForHref(currentChapterAbsPath, href) ?: return@launch
            withContext(Dispatchers.Main) { onNavigationComplete(targetPage) }
        }
    }

    suspend fun findStablePageForHref(currentChapterAbsPath: String, href: String): Int? = withContext(Dispatchers.IO) {
        Timber.i("Navigating to href: '$href' from chapter: '$currentChapterAbsPath'")

        val (targetChapterIndex, anchor) = resolveChapterAndAnchorForHref(currentChapterAbsPath, href) ?: run {
            Timber.w("Could not resolve href '$href' to a valid chapter path.")
            return@withContext null
        }

        findStablePageForAnchor(targetChapterIndex, anchor)
    }

    suspend fun findStableLocatorForHref(currentChapterAbsPath: String, href: String): Locator? = withContext(Dispatchers.IO) {
        val (targetChapterIndex, anchor) = resolveChapterAndAnchorForHref(currentChapterAbsPath, href) ?: run {
            Timber.w("Could not resolve href '$href' to a valid chapter path.")
            return@withContext null
        }

        findStableLocatorForAnchor(targetChapterIndex, anchor)
    }

    /**
     * The chapter an href lands in, plus its anchor.
     *
     * The path is a hint, not the destination: a Word TOC page and the headings it points
     * at become separate chapters, and office imports give no page a `baseHref` at all. When
     * the path's chapter does not define the anchor (or the path matches no chapter), the
     * anchor identifies the right chapter by itself.
     */
    private fun resolveChapterAndAnchorForHref(
        currentChapterAbsPath: String,
        href: String,
    ): Pair<Int, String?>? {
        val (targetChapterPath, anchor) = resolveHref(currentChapterAbsPath, href)
        val pathChapterIndex = targetChapterPath
            ?.let { path -> chapters.indexOfFirst { it.absPath == path } }
            ?.takeIf { it >= 0 }
        val anchorChapterIndex = anchor?.let { value ->
            EpubFragmentLookup.findChapterIndexContainingAnchor(
                chapters = chapters,
                extractionBasePath = extractionBasePath,
                anchor = value,
                preferredIndex = pathChapterIndex,
            )
        }
        val chapterIndex = anchorChapterIndex ?: pathChapterIndex ?: return null
        return chapterIndex to anchor
    }

    /**
     * Page for a search hit.
     *
     * The locator path already resolves the hit in the paginator's own text
     * (word-start ordinal, then the hit's quote when the texts drifted), so the
     * old block-by-block re-count is gone: it used raw substring matching, only
     * looked at four block types, and silently fell back to the chapter's first
     * page — which is what made footnote/endnote hits page backwards.
     */
    suspend fun findStablePageForSearchResult(result: SearchResult): Int? = withContext(Dispatchers.IO) {
        val targetChapterIndex = result.locationInSource
        Timber.i("Finding page for search result: '${result.query}' in chapter $targetChapterIndex")

        findStableLocatorForSearchResult(result)?.let { locator ->
            findStablePageForLocator(locator)?.let { page ->
                Timber.i("Found exact search result locator $locator on absolute page $page")
                return@withContext page
            }
        }

        // Last resort: land inside the hit's chapter instead of claiming a page.
        val chapterStartPage = ensureStableSpineStart(targetChapterIndex)
        Timber.w("Search result '${result.query}' unresolved in chapter $targetChapterIndex; landing at chapter start $chapterStartPage")
        chapterStartPage
    }

    suspend fun findStableLocatorForSearchResult(result: SearchResult): Locator? = withContext(Dispatchers.IO) {
        if (result.sourceMatch != null) return@withContext layoutSources?.searchTarget(result)
        val chapter = chapters.getOrNull(result.locationInSource) ?: return@withContext null
        val blocks = getCachedSpineBlocks(chapter, result.locationInSource)
        findLocatorForSearchResultInBlocks(result, blocks)
    }

    override fun findPageForSearchResult(result: SearchResult, onResult: (pageIndex: Int) -> Unit) {
        if (isDisposed()) return
        paginatorScope.launch(Dispatchers.IO) {
            if (isDisposed()) return@launch
            val page = findStablePageForSearchResult(result) ?: return@launch
            withContext(Dispatchers.Main) { onResult(page) }
        }
    }

    override fun findPageForCfiAndOffset(chapterIndex: Int, cfi: String, charOffset: Int): Int? {
        val index = chapterCharacterIndex[chapterIndex]
        if (index.isNullOrEmpty()) {
            Timber.tag("TTS_PAGE_JUMP_DIAG").w("Lookup failed: No character index for chapter $chapterIndex")
            return null
        }

        val targetPath = CfiUtils.getPath(cfi)

        val matches = index.filter { range ->
            val rangePath = CfiUtils.getPath(range.cfi)
            val pathMatches = targetPath == rangePath || targetPath.startsWith(rangePath)
            val offsetMatches = charOffset >= range.startOffset && charOffset < range.endOffset
            pathMatches && offsetMatches
        }

        val foundRange = matches.maxByOrNull { CfiUtils.getPath(it.cfi).length }

        return if (foundRange != null) {
            val chapterStartPage = chapterStartPageIndices[chapterIndex]
            if (chapterStartPage == null) {
                null
            } else {
                val absolutePage = chapterStartPage + foundRange.pageInChapter
                absolutePage
            }
        } else {
            null
        }
    }

    private fun findPageInChapterForLocator(locator: Locator, chapterPages: List<Page>): Int? {
        val targetChapterIndex = locator.chapterIndex
        chapterTextRangeIndex[targetChapterIndex]?.pageForTextPosition(locator)?.let { return it }

        chapterPageNavigationIndex[targetChapterIndex]
            ?.firstOrNull { locator.blockIndex in it.firstBlockIndex..it.lastBlockIndex }
            ?.let { entry ->
                Timber.tag("POS_DIAG").w("findPageInChapterForLocator: Using block-range fallback pageInChapter ${entry.pageInChapter}")
                return entry.pageInChapter
            }

        var fallbackPageInChapter = -1

        for ((pageIndex, page) in chapterPages.withIndex()) {
            val allTextBlocks = getAllTextBlocks(page.content)
            if (allTextBlocks.any { it.blockIndex == locator.blockIndex }) {
                Timber.tag("POS_DIAG").d("findPageInChapterForLocator: Found target blockIndex ${locator.blockIndex} on PageInChapter $pageIndex")
            }
            for (textBlock in allTextBlocks) {
                if (textBlock.blockIndex == locator.blockIndex) {
                    if (fallbackPageInChapter == -1) {
                        fallbackPageInChapter = pageIndex
                    }
                    val startOffsetOnPage = textBlock.startCharOffsetInSource
                    val endOffsetOnPage = startOffsetOnPage + textBlock.content.length

                    Timber.tag("POS_DIAG").d(" -> Block Match: page=$pageIndex, targetOffset=${locator.charOffset}, blockRange=[$startOffsetOnPage, $endOffsetOnPage]")

                    val isInside = locator.charOffset in startOffsetOnPage..<endOffsetOnPage
                    if (isInside) {
                        Timber.tag("POS_DIAG").i("findPageInChapterForLocator: FOUND match on pageInChapter $pageIndex")
                        return pageIndex
                    }

                    if (textBlock.content.isEmpty() && locator.charOffset == startOffsetOnPage) {
                        Timber.tag("POS_DIAG").i("findPageInChapterForLocator: FOUND empty block match on pageInChapter $pageIndex")
                        return pageIndex
                    }
                }
            }

            if (fallbackPageInChapter == -1) {
                for (block in page.content) {
                    if (block.blockIndex == locator.blockIndex) {
                        fallbackPageInChapter = pageIndex
                        break
                    }
                }
            }
        }

        if (fallbackPageInChapter != -1) {
            Timber.tag("POS_DIAG").w("findPageInChapterForLocator: Exact offset not found, using block-start fallback pageInChapter $fallbackPageInChapter")
            return fallbackPageInChapter
        }

        return null
    }

    suspend fun resolveChapterPage(locator: Locator): Int? {
        val pages = ensureSpineItemPaginated(locator.chapterIndex) ?: return null
        return findPageInChapterForLocator(locator, pages)
    }

    /** Measured counts may be restored before the in-memory text index. */
    internal suspend fun indexedTextPage(locator: Locator): Int? = withContext(Dispatchers.IO) {
        val source = locator.chapterIndex
        if (chapterTextRangeIndex[source] == null) ensureSpineItemPaginated(source)
        val local = chapterTextRangeIndex[source]?.pageForTextPosition(locator)
            ?: return@withContext findPageForLocator(locator)
        chapterStartPageIndices[source]?.plus(local)
    }

    internal suspend fun firstTextOnPage(page: Int): Locator? = withContext(Dispatchers.IO) {
        val source = findChapterIndexForPage(page) ?: return@withContext null
        if (chapterPageNavigationIndex[source] == null) ensureSpineItemPaginated(source)
        val start = chapterStartPageIndices[source] ?: return@withContext null
        val entry = chapterPageNavigationIndex[source]?.getOrNull(page - start) ?: return@withContext null
        val block = entry.firstTextBlockIndex ?: return@withContext null
        if (entry.firstTextEndOffset <= entry.firstTextCharOffset) return@withContext null
        Locator(source, block, entry.firstTextCharOffset)
    }

    suspend fun findPageForLocator(locator: Locator): Int? {
        val page = resolveChapterPage(locator) ?: return null
        return (chapterStartPageIndices[locator.chapterIndex] ?: 0) + page
    }

    fun getLocatorForPage(pageIndex: Int): Locator? {
        val chapterIndex = findChapterIndexForPage(pageIndex) ?: return null
        val chStart = chapterStartPageIndices[chapterIndex] ?: 0

        Timber.tag("POS_DIAG").d("getLocatorForPage: Request pageIndex=$pageIndex. Resolved chapterIndex=$chapterIndex (starts at $chStart). PageInChapter=${pageIndex - chStart}")
        chapterPageNavigationIndex[chapterIndex]?.getOrNull(pageIndex - chStart)?.let { entry ->
            entry.firstTextBlockIndex?.let { blockIndex ->
                return Locator(
                    chapterIndex = chapterIndex,
                    blockIndex = blockIndex,
                    charOffset = entry.firstTextCharOffset
                )
            }
            if (entry.firstBlockIndex >= 0) {
                return Locator(
                    chapterIndex = chapterIndex,
                    blockIndex = entry.firstBlockIndex,
                    charOffset = 0
                )
            }
        }

        val pageContent = getPageContent(pageIndex) ?: return null

        Timber.tag("POS_DIAG").d("getLocatorForPage: Inspecting page $pageIndex (chapter=$chapterIndex). Total top-level blocks=${pageContent.content.size}")

        val allTextBlocks = getAllTextBlocks(pageContent.content)
        val firstTextBlock = allTextBlocks.firstOrNull { it.content.text.isNotBlank() } ?: allTextBlocks.firstOrNull()

        Timber.tag("POS_DIAG").d("getLocatorForPage: allTextBlocks count=${allTextBlocks.size}. Selected blockIndex=${firstTextBlock?.blockIndex}, charOffset=${firstTextBlock?.startCharOffsetInSource}, text snippet='${firstTextBlock?.content?.text?.take(20)?.replace("\n", " ")}'")

        if (firstTextBlock != null) {
            val locator = Locator(
                chapterIndex = chapterIndex,
                blockIndex = firstTextBlock.blockIndex,
                charOffset = firstTextBlock.startCharOffsetInSource
            )
            Timber.tag("POS_DIAG").d("getLocatorForPage: Generated $locator for absolute page $pageIndex")
            return locator
        } else {
            val firstBlock = pageContent.content.firstOrNull() ?: return null
            val locator = Locator(
                chapterIndex = chapterIndex,
                blockIndex = firstBlock.blockIndex,
                charOffset = 0
            )
            Timber.tag("POS_DIAG").d("getLocatorForPage: Generated fallback $locator for absolute page $pageIndex")
            return locator
        }
    }

    override fun findPageForCfi(chapterIndex: Int, cfi: String, onResult: (pageIndex: Int) -> Unit) {
        if (isDisposed()) return
        paginatorScope.launch(Dispatchers.IO) {
            if (isDisposed()) return@launch
            Timber.i("findPageForCfi: Starting search for CFI: '$cfi' in chapter: '$chapterIndex'")

            val chapterPages = ensureSpineItemPaginated(chapterIndex)
            val chapterStartPage = ensureStableSpineStart(chapterIndex)
            Timber.d("findPageForCfi: Chapter $chapterIndex starts at absolute page $chapterStartPage.")

            if (chapterPages == null || chapterStartPage == null) {
                Timber.e("CFI Navigation failed: Could not stabilize target chapter $chapterIndex.")
                return@launch
            }
            Timber.d("findPageForCfi: Chapter $chapterIndex has ${chapterPages.size} pages.")

            val (basePath, offset) = cfi.split(':').let {
                it[0] to (it.getOrNull(1)?.toIntOrNull() ?: 0)
            }

            val sanitizedBasePath = if (basePath.startsWith("/2/")) {
                "/" + basePath.substring(3)
            } else {
                basePath
            }

            Timber.d("findPageForCfi: Parsed CFI into sanitizedBasePath='$sanitizedBasePath' (from '$basePath') and offset=$offset.")

            var targetPageInChapter = 0
            var foundMatch = false

            pageLoop@ for ((pageIndex, page) in chapterPages.withIndex()) {
                for (block in page.content) {
                    val blockCfi = block.cfi ?: continue

                    if (blockCfi.endsWith(sanitizedBasePath)) {
                        val index = blockCfi.lastIndexOf(sanitizedBasePath)
                        val isGenuineSuffix = (index == 0) || (index > 0 && blockCfi[index - 1] == '/')
                        if (!isGenuineSuffix) continue

                        Timber.d("findPageForCfi: Potential CFI match on page $pageIndex. Input base: '$basePath', Block CFI: '$blockCfi'.")

                        val blockMatches = when (block) {
                            is TextContentBlock -> {
                                val start = block.startCharOffsetInSource
                                val end = block.endCharOffsetInSource
                                val contentLength = block.content.length
                                val finalEnd = if (end >= 0) end else (start + contentLength)
                                val match = offset in start..<finalEnd
                                Timber.d("findPageForCfi: TextBlock check: offset ($offset) in range [$start, $finalEnd)? -> $match")
                                match
                            }
                            else -> {
                                val match = offset == 0
                                Timber.d("findPageForCfi: Non-TextBlock check: offset is 0? -> $match")
                                match
                            }
                        }

                        if (blockMatches) {
                            targetPageInChapter = pageIndex
                            foundMatch = true
                            Timber.i("findPageForCfi: SUCCESS. Found precise match on page $pageIndex of chapter.")
                            break@pageLoop
                        }
                    }
                }
            }

            if (!foundMatch) {
                Timber.w("Could not find a precise character-offset match for CFI '$cfi'. Falling back to best-effort suffix match.")
                var bestMatchLength = -1
                chapterPages.forEachIndexed { pageIndex, page ->
                    for (block in page.content) {
                        val blockCfi = block.cfi ?: continue
                        if (blockCfi.endsWith(sanitizedBasePath)) {
                            val index = blockCfi.lastIndexOf(sanitizedBasePath)
                            val isGenuineSuffix = (index == 0) || (index > 0 && blockCfi[index - 1] == '/')
                            if (isGenuineSuffix && blockCfi.length > bestMatchLength) {
                                targetPageInChapter = pageIndex
                                bestMatchLength = blockCfi.length
                                Timber.d("findPageForCfi: Fallback found better prefix match on page $pageIndex. New best match length: $bestMatchLength (Block CFI: '$blockCfi')")
                            }
                        }
                    }
                }
            }

            val finalPageIndex = chapterStartPage + targetPageInChapter
            Timber.i("findPageForCfi: Search complete. finalPageIndex: $finalPageIndex (start: $chapterStartPage + pageInChapter: $targetPageInChapter)")
            withContext(Dispatchers.Main) { onResult(finalPageIndex) }
        }
    }

    private fun resolveHref(currentChapterPath: String, href: String): Pair<String?, String?> {
        try {
            val decodedHref = URLDecoder.decode(href, "UTF-8")
            val (pathPart, anchorPart) = decodedHref.split('#', limit = 2).let {
                if (it.size > 1) it[0] to it[1] else it[0] to null
            }

            if (pathPart.isBlank()) {
                Timber.d("Href path is blank, resolving to current chapter: $currentChapterPath")
                return currentChapterPath to anchorPart
            }

            val targetPath = URI(currentChapterPath).resolve(pathPart).normalize().path
            Timber.d("Resolved href '$href' to target path '$targetPath'")

            val targetChapter = chapters.find {
                try {
                    URI(it.absPath).normalize().path == targetPath
                } catch (_: Exception) {
                    false
                }
            }

            if (targetChapter == null) {
                Timber.w("Could not find a matching chapter for path: $targetPath")
            }

            return targetChapter?.absPath to anchorPart
        } catch (e: Exception) {
            Timber.e(e, "Failed to resolve href: $href")
            return null to null
        }
    }
}

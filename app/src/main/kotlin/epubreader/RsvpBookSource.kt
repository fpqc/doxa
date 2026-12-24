package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.epub.SourceToc
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.data.point
import io.github.fpqc.doxa.paginatedreader.readerSearchTextBlocks
import io.github.fpqc.doxa.shared.reader.RsvpSourceBlock
import io.github.fpqc.doxa.shared.reader.RsvpWord
import io.github.fpqc.doxa.shared.reader.tokenizeBlocks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import timber.log.Timber

internal data class RsvpSpineData(val spineIndex: Int, val words: List<RsvpWord>, val title: String?)

internal sealed interface RsvpSpineLoadResult {
    data class Loaded(val data: RsvpSpineData) : RsvpSpineLoadResult
    data object Unavailable : RsvpSpineLoadResult
}

internal interface RsvpSpineProvider {
    val spineCount: Int
    suspend fun toc(): SourceToc? = null
    suspend fun loadSpine(spineIndex: Int): RsvpSpineLoadResult
    suspend fun captureAuthoredOffset(locator: Locator): Int?
    suspend fun resolveLocator(spineIndex: Int, blockIndex: Int, charOffset: Int, authoredOffset: Int?): Locator?
    suspend fun titleFor(spineIndex: Int, authoredOffset: Int?): String?
    suspend fun progressFor(spineIndex: Int, authoredOffset: Int?, isBookEnd: Boolean): Float?
}

internal class PaginatorRsvpSpineProvider(
    private val paginator: BookPaginator,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val cpuDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : RsvpSpineProvider {
    override val spineCount get() = paginator.sourceCount
    override suspend fun toc() = paginator.layoutSources?.toc()

    override suspend fun loadSpine(spineIndex: Int): RsvpSpineLoadResult {
        if (spineIndex !in 0 until spineCount) return RsvpSpineLoadResult.Unavailable
        val loaded = readSource(spineIndex) {
            val sources = paginator.layoutSources
            val indexed = sources?.source(spineIndex)
            val words = if (indexed != null) {
                withContext(cpuDispatcher) {
                    val visible = indexed.visible
                    val blocks = visible.blocks.map { block ->
                        ensureActive()
                        RsvpSourceBlock(block.index, visible.text.substring(block.start, block.end), block.origin)
                    }
                    tokenizeBlocks(spineIndex, blocks) { blockIndex, charOffset ->
                        ensureActive()
                        indexed.point(Locator(spineIndex, blockIndex, charOffset))?.offset
                    }
                }
            } else {
                val blocks = paginator.getFlowBlocksForSpineItem(spineIndex) ?: return@readSource null
                withContext(cpuDispatcher) {
                    tokenizeBlocks(spineIndex, readerSearchTextBlocks(blocks).map {
                        RsvpSourceBlock(it.blockIndex, it.text, it.charOffsetInSource)
                    }) { _, _ ->
                        ensureActive()
                        null
                    }
                }
            }
            RsvpSpineData(spineIndex, words, sources?.documents?.getOrNull(spineIndex)?.title)
        }
        return loaded?.let(RsvpSpineLoadResult::Loaded) ?: RsvpSpineLoadResult.Unavailable
    }

    override suspend fun captureAuthoredOffset(locator: Locator): Int? = readSource(locator.chapterIndex) {
        paginator.layoutSources?.capture(locator)?.offset
    }

    override suspend fun resolveLocator(spineIndex: Int, blockIndex: Int, charOffset: Int, authoredOffset: Int?): Locator? {
        val fallback = Locator(spineIndex, blockIndex, charOffset)
        if (authoredOffset == null) return fallback
        return readSource(spineIndex) {
            paginator.layoutSources?.resolve(SourcePoint(spineIndex, authoredOffset), nearest = true)
        } ?: fallback
    }

    override suspend fun titleFor(spineIndex: Int, authoredOffset: Int?): String? = readSource(spineIndex) {
        val sources = paginator.layoutSources ?: return@readSource null
        sources.toc().active(SourcePoint(spineIndex, authoredOffset ?: 0))?.title
            ?: sources.documents.getOrNull(spineIndex)?.title
    }

    override suspend fun progressFor(spineIndex: Int, authoredOffset: Int?, isBookEnd: Boolean): Float? =
        readSource(spineIndex) {
            paginator.layoutSources?.progress(SourcePoint(spineIndex, authoredOffset ?: 0), end = isBookEnd)
        }

    private suspend fun <T> readSource(spineIndex: Int, read: suspend () -> T?): T? = withContext(ioDispatcher) {
        try {
            read()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Timber.w(failure, "Could not read RSVP source %d", spineIndex)
            null
        }
    }
}

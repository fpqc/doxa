package io.github.fpqc.doxa.paginatedreader.data

import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.epub.SourceToc
import io.github.fpqc.doxa.paginatedreader.Locator
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Independent of the paginator lifetime. Queued writes keep the producing
 * layout's immutable inputs, never the screen, activity or a mutable provider. */
internal class LayoutSources(
    cache: File, bookId: String, input: BookProcessingInput, private val directory: File
) {
    private val spine = requireNotNull(input.sourceSpine)
    private val files = spine.files
    val documents get() = files
    private val targets = spine.navigation.mapNotNull { it.fragmentId?.takeIf(String::isNotBlank) }.toSet()
    private val summaries = arrayOfNulls<Pair<Int, Map<String, Int>>>(files.size)
    private val tocLock = Mutex()
    @Volatile private var sections: SourceToc? = null

    suspend fun speechToc(index: Int): SourceToc =
        sections ?: SourceToc.window(spine, index) { summary(it).second }

    suspend fun toc(): SourceToc = tocLock.withLock {
        sections ?: run {
            val wanted = spine.navigation.filter { !it.fragmentId.isNullOrBlank() }.map { it.absolutePath }.toSet()
            for (file in files) if (file.path in wanted) summary(file.index)
            SourceToc.resolve(files, spine.navigation, emptyList()) {
                summaries[it.index]?.second.orEmpty().asSequence().map { entry -> entry.toPair() }
            }.also { sections = it }
        }
    }

    suspend fun searchTarget(result: io.github.fpqc.doxa.shared.SearchResult): Locator? {
        val match = result.sourceMatch ?: return null
        val file = result.locationInSource
        val doc = source(file) ?: return null
        return if (doc.address.visible == match.projection) Locator(file, match.block, match.character)
            else doc.locate(SourcePoint(file, match.offset))
    }

    private val indexLock = Mutex()
    private var starts: LongArray? = null
    private val artifacts = SourceArtifacts(cache, bookId, input)
    fun sentenceCounts(): IntArray? = artifacts.sentenceCounts(spine)
    private val lock = Mutex()
    private var recent: IndexedSource? = null

    private val root by lazy { directory.canonicalFile }

    private fun html(file: io.github.fpqc.doxa.epub.SourceDocument): String {
        val path = File(root, file.contentPath).canonicalFile
        require(path.toPath().startsWith(root.toPath()))
        return path.readText()
    }

    private fun rememberSummary(index: Int, length: Int, anchors: Map<String, Int>): Pair<Int, Map<String, Int>> {
        val summary = length to if (targets.isEmpty()) emptyMap() else anchors.filterKeys { it in targets }
        summaries[index] = summary
        return summary
    }

    private suspend fun summary(index: Int) = withContext(Dispatchers.IO) {
        lock.withLock {
            summaries[index] ?: run {
                val file = files[index]
                val (length, anchors) = artifacts.summary(file, html(file), root)
                rememberSummary(index, length, anchors)
            }
        }
    }

    suspend fun source(index: Int): IndexedSource? = withContext(Dispatchers.IO) {
        lock.withLock {
            recent?.takeIf { it.logical.sourceIndex == index }?.let { return@withLock it }
            val file = files.getOrNull(index) ?: return@withLock null
            try {
                artifacts.open(file, html(file), root).also {
                    if (summaries[index] == null) rememberSummary(index, it.logical.text.length, it.anchors)
                    recent = it
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                Timber.w(failure, "Source projection unavailable for document %d", index)
                null
            }
        }
    }

    /** One array of cumulative UTF-16 lengths per layout. No page bindings
     * or rendered blocks are required, including for image-only files. */
    suspend fun progress(point: SourcePoint, end: Boolean): Float? = withContext(Dispatchers.IO) {
        if (point.sourceIndex !in files.indices) return@withContext null
        val offsets = indexLock.withLock {
            starts ?: try {
                LongArray(files.size + 1).also { values ->
                    for (i in files.indices) values[i + 1] = values[i] + summary(i).first
                    starts = values
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                Timber.w(failure, "Cannot determine book extent")
                return@withContext null
            }
        }
        offsets.sourceProgress(point, end)
    }

    suspend fun capture(locator: Locator): SourcePoint? = source(locator.chapterIndex)?.point(locator)

    suspend fun resolve(point: SourcePoint, nearest: Boolean = false): Locator? =
        source(point.sourceIndex)?.locate(point, nearest)
}

/** A pending position carries either an authored point or its original layout.
 * Resolve the latter on the ordered writer, even if the UI has already rotated. */
internal data class CapturedPosition(val layout: LayoutSources, val locator: Locator, private val exact: SourcePoint? = null) {
    suspend fun point(): SourcePoint? = exact ?: layout.capture(locator)
    suspend fun project(target: LayoutSources): Locator? =
        if (target === layout && exact == null) locator else point()?.let { target.resolve(it, nearest = true) }
}

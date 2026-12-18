package com.aryan.reader.paginatedreader.data

import com.aryan.reader.epub.SourcePoint
import com.aryan.reader.epub.SourceToc
import com.aryan.reader.paginatedreader.Locator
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
    private val tocLock = Mutex()
    private var sections: SourceToc? = null

    suspend fun toc(): SourceToc = tocLock.withLock {
        sections ?: run {
            val wanted = spine.navigation.filter { !it.fragmentId.isNullOrBlank() }
                .groupBy { it.absolutePath }
            val ids = mutableMapOf<Int, Map<String, Int>>()
            for (file in files) {
                val targets = wanted[file.path]?.mapNotNull { it.fragmentId }?.toSet() ?: continue
                ids[file.index] = requireNotNull(source(file.index)).anchors.filterKeys { it in targets }
            }
            SourceToc.resolve(files, spine.navigation, emptyList()) {
                ids[it.index].orEmpty().asSequence().map { entry -> entry.toPair() }
            }.also { sections = it }
        }
    }

    suspend fun searchTarget(result: com.aryan.reader.shared.SearchResult): Locator? {
        val match = result.sourceMatch ?: return null
        val file = result.locationInSource
        val doc = source(file) ?: return null
        return if (doc.address.visible == match.projection) Locator(file, match.block, match.character)
            else doc.locate(SourcePoint(file, match.offset))
    }

    private val indexLock = Mutex()
    private var starts: LongArray? = null
    private val artifacts = SourceArtifacts(cache, bookId, input)
    private val lock = Mutex()
    private var recent: IndexedSource? = null

    suspend fun source(index: Int): IndexedSource? = withContext(Dispatchers.IO) {
        lock.withLock {
            recent?.takeIf { it.logical.sourceIndex == index }?.let { return@withLock it }
            val file = files.getOrNull(index) ?: return@withLock null
            try {
                val root = directory.canonicalFile
                val path = File(root, file.contentPath).canonicalFile
                if (!path.toPath().startsWith(root.toPath())) return@withLock null
                val address = artifacts.prepareFile(file, path.readText(), root, 1)
                artifacts.load(index, address)?.also { recent = it }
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
                val key = artifacts.prepare(spine, directory, 1) { true } ?: return@withContext null
                val records = artifacts.addresses(key) ?: return@withContext null
                if (records.size != files.size || records.any { it.length < 0 }) return@withContext null
                LongArray(files.size + 1).also { values ->
                    records.forEachIndexed { i, record -> values[i + 1] = values[i] + record.length }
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

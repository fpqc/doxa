package io.github.fpqc.doxa.paginatedreader.data

import androidx.compose.ui.unit.Constraints
import io.github.fpqc.doxa.applyBookReplacementsToHtmlDocument
import io.github.fpqc.doxa.epub.SourceDocument
import io.github.fpqc.doxa.epub.SourceSpine
import io.github.fpqc.doxa.epub.SourceToc
import io.github.fpqc.doxa.epub.indexSource
import io.github.fpqc.doxa.epub.epubContentFilePath
import io.github.fpqc.doxa.paginatedreader.AndroidHtmlResourceResolver
import io.github.fpqc.doxa.paginatedreader.Page
import io.github.fpqc.doxa.epub.stream.SourceText
import io.github.fpqc.doxa.paginatedreader.ConditionalSource
import io.github.fpqc.doxa.paginatedreader.HtmlSourceRun
import io.github.fpqc.doxa.paginatedreader.SourceMedia
import io.github.fpqc.doxa.paginatedreader.SpeechMask
import io.github.fpqc.doxa.paginatedreader.HtmlWork
import io.github.fpqc.doxa.paginatedreader.SOURCE_WORK_BUDGET
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferencesJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import io.github.fpqc.doxa.paginatedreader.parseBookHtml
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Keys identify immutable artifacts. Layout and worker choices never enter the logical key. */
internal fun sourceKey(vararg values: String): String {
    val sha = MessageDigest.getInstance("SHA-256")
    for (value in values) {
        val bytes = value.toByteArray()
        sha.update(bytes.size.toString().toByteArray())
        sha.update(0.toByte())
        sha.update(bytes)
    }
    return java.math.BigInteger(1, sha.digest()).toString(16).padStart(64, '0')
}

@Serializable
internal data class SourceAddress(val logical: String, val visible: String, val length: Int = -1)

@Serializable
private data class Rule(val query: String, val parent: Int?)

@Serializable
private data class LogicalFile(
    val index: Int, val text: String, val anchors: Map<String, Int>, val ends: IntArray,
    val sentences: IntArray, val rules: List<Rule>
) {
    fun outcomes(bounds: Constraints, dark: Boolean): List<Boolean> =
        if (rules.isEmpty()) emptyList()
        else SourceMedia(rules.map { SourceMedia.Condition(it.query, it.parent, false) }).evaluate(bounds, dark)
}

@Serializable
private data class VisibleFile(val logical: String, val text: String, val intervals: IntArray, val blocks: IntArray,
    val objects: Map<Int, Int>, val speechOmissions: List<Int>)

internal data class IndexedSource(
    val address: SourceAddress, val logical: SourceText, val anchors: Map<String, Int>,
    val visible: ConditionalSource.Projection,
    val mask: SpeechMask? = null
)

/** The ordered manifest is published last. No partially assembled book is readable. */
internal class SourceArtifacts(cache: File, bookId: String, private val input: BookProcessingInput) {
    private val root = File(cache, "source-stream/$LATEST_PROCESSING_VERSION/${sourceKey(bookId)}")
    private val sheets = input.bookCss.values.toList()
    private val preferences = ReaderBookReplacementPreferencesJson.decodeOrEmpty(input.bookReplacementPreferencesJson)
    private val identity = sourceKey(bookId, LATEST_PROCESSING_VERSION.toString(), "quotes-1-notes-1",
        input.bookLanguage, input.bookReplacementFileId, input.bookReplacementPreferencesJson,
        *sheets.toTypedArray())
    private val bounds = Constraints(maxWidth = input.constraintsMaxWidth, maxHeight = input.constraintsMaxHeight)

    /** A foreground layout can fill any records the background worker did not see.
     * Use independent layout providers for parallel workers and check generation after suspension. */
    suspend fun complete(
        spine: SourceSpine, directory: File, current: suspend () -> Boolean,
        verifyLayout: Boolean = false, workers: Int = 1, layout: suspend (SourceDocument, String) -> List<Page>?
    ): IndexedBook? {
        val starts = IntArray(spine.files.size + 1)
        val textStarts = LongArray(spine.files.size + 1)
        val targets = spine.navigation.mapNotNull { it.fragmentId }.toSet()
        val anchors = arrayOfNulls<List<Pair<String, Int>>>(spine.files.size)
        // Each binding owns its slot. Fold counts only after all workers have joined.
        val key = prepareFiles(spine, directory, workers, originalLayout = layout, verifyLayout = verifyLayout,
            current = current, onBound = { index, address, ids, pages ->
                textStarts[index + 1] = address.length.toLong()
                anchors[index] = ids.filterKeys { it in targets }.toList()
                starts[index + 1] = pages.pages.size
            }) ?: return null
        for (i in spine.files.indices) {
            textStarts[i + 1] += textStarts[i]
            starts[i + 1] = Math.addExact(starts[i], starts[i + 1])
        }
        val records = addresses(key) ?: return null
        if (records.size != spine.files.size) return null
        val toc = SourceToc.resolve(spine.files, spine.navigation, emptyList()) {
            anchors[it.index].orEmpty().asSequence()
        }
        if (!current()) return null
        return IndexedBook(toc, records, starts, textStarts, this)
    }

    suspend fun prepare(
        spine: SourceSpine, directory: File, workers: Int,
        measured: suspend (Int, ByteArray) -> List<Page>? = { _, _ -> null },
        current: suspend () -> Boolean
    ) = prepareFiles(spine, directory, workers, measured = measured, current = current)

    private suspend fun prepareFiles(
        spine: SourceSpine, directory: File, workers: Int,
        onBound: (Int, SourceAddress, Map<String, Int>, SourcePageMap) -> Unit = { _, _, _, _ -> },
        originalLayout: (suspend (SourceDocument, String) -> List<Page>?)? = null,
        verifyLayout: Boolean = false,
        measured: suspend (Int, ByteArray) -> List<Page>? = { _, _ -> null },
        current: suspend () -> Boolean
    ): String? = coroutineScope {
        require(workers > 0)
        val base = directory.canonicalFile
        // Match by original path and occurrence rank. A synthetic section never qualifies.
        val slots = input.chapters.indices.groupBy {
            val chapter = input.chapters[it]
            chapter.absPath to epubContentFilePath(chapter.htmlFilePath)
        }
        val matches = mutableMapOf<Int, Int>()
        for ((path, files) in spine.files.groupBy { it.path to it.contentPath }) {
            val indices = slots[path] ?: continue
            if (indices.size == files.size) files.forEachIndexed { rank, file -> matches[file.index] = indices[rank] }
        }
        val counts = IntArray(spine.files.size)
        val ordered = mutableListOf<SourceAddress>()
        for (files in spine.files.chunked(workers)) {
            if (!current()) return@coroutineScope null
            ordered += files.mapIndexed { offset, file ->
                val index = ordered.size + offset
                async(Dispatchers.IO) {
                    ensureActive()
                    require(file.index == index)
                    val path = File(base, file.contentPath).canonicalFile
                    require(path.toPath().startsWith(base.toPath()))
                    val bytes = path.readBytes()
                    val html = bytes.toString(Charsets.UTF_8)
                    val prepared = prepareProjection(file, html, base, if (files.size == 1) workers else 1)
                    counts[index] = prepared.raw.sentences.size / 3
                    val address = prepared.address
                    val cached = if (verifyLayout) null else cachedPages(address)
                    val map = cached ?: run {
                        val pages = if (originalLayout != null) originalLayout(file, html)
                            else matches[index]?.let { measured(it, bytes) }
                        ensureActive()
                        if (pages != null && current()) {
                            // Layout suspends. Revalidate both records before publishing a new binding.
                            pageMap(index, address, pages)
                        } else null
                    }
                    if (originalLayout != null) onBound(index, address, prepared.raw.anchors, map ?: return@async null)
                    address
                }
            }.awaitAll().map { it ?: return@coroutineScope null }
        }
        ensureActive()
        if (!current()) return@coroutineScope null
        val manifest = Json.encodeToString(ordered)
        val key = sourceKey(identity, Json.encodeToString(spine), manifest)
        publish("book-$key", manifest)
        // Optional progress metadata only. Never make successful indexing depend on it.
        try {
            publish(progressKey(spine), Json.encodeToString(counts))
        } catch (_: IOException) { /* A later layout can fall back to extraction lengths. */ }
        key
    }

    private class Prepared(val address: SourceAddress, val raw: LogicalFile, val view: VisibleFile)

    // The reader already decoded and verified both records while preparing the
    // projection. Use the same snapshot instead of reading both files again.
    internal suspend fun open(file: SourceDocument, html: String, directory: File): IndexedSource {
        val prepared = prepareProjection(file, html, directory, 1)
        return restore(prepared.address, prepared.raw, prepared.view)
    }

    /** A progress or TOC query never needs a visible projection. On a cold
     * open, keep the compiled source local so a following mask build can share it. */
    private inner class Preparation(
        val file: SourceDocument, val html: String, val directory: File, val workers: Int
    ) {
        val id = sourceKey(identity, file.index.toString(), file.path, html)
        val compiled by lazy(LazyThreadSafetyMode.NONE) {
            val document = parseBookHtml(html, file.path)
            document.outputSettings().prettyPrint(false)
            document.select("math").forEach { math ->
                val placeholder = org.jsoup.nodes.Element("math-placeholder")
                if (math.hasAttr("id")) placeholder.attr("id", math.id())
                math.replaceWith(placeholder)
            }
            applyBookReplacementsToHtmlDocument(document, preferences, input.bookReplacementFileId)
            ConditionalSource.compile(document.outerHtml(), sheets, input.bookLanguage,
                if (workers > 1) HtmlWork(SOURCE_WORK_BUDGET, workers.coerceAtMost(4)) else null,
                AndroidHtmlResourceResolver, file.path, directory.path)
        }

        suspend fun logical(): LogicalFile {
            read<LogicalFile>("text-$id")?.takeIf { it.index == file.index }?.let { return it }
            val parsed = compiled
            val logical = indexSource(file.index, input.bookLanguage, parsed.text, SOURCE_WORK_BUDGET, workers)
            val triples = IntArray(logical.sentences.size * 3)
            logical.sentences.forEachIndexed { i, sentence ->
                triples[i * 3] = sentence.block
                triples[i * 3 + 1] = sentence.range.start.offset
                triples[i * 3 + 2] = sentence.range.endExclusive
            }
            return LogicalFile(file.index, parsed.text, parsed.anchors, logical.blocks.map { it.endExclusive }.toIntArray(),
                triples, parsed.conditions.map { Rule(it.query, it.parent) }).also {
                publish("text-$id", Json.encodeToString(it))
            }
        }
    }

    suspend fun summary(file: SourceDocument, html: String, directory: File): Pair<Int, Map<String, Int>> {
        val record = Preparation(file, html, directory, 1).logical()
        return record.text.length to record.anchors
    }

    private suspend fun prepareProjection(file: SourceDocument, html: String, directory: File, workers: Int): Prepared {
        val preparation = Preparation(file, html, directory, workers)
        val id = preparation.id
        val record = preparation.logical()
        val outcomes = record.outcomes(bounds, input.dark).joinToString("") { if (it) "1" else "0" }
        val mask = sourceKey(id, "visible-blocks-2", outcomes)
        val view = read<VisibleFile>("mask-$mask")?.takeIf { it.logical == id } ?: run {
            val projection = preparation.compiled.project(bounds, input.dark)
            val intervals = IntArray(projection.runs.size * 4)
            projection.runs.forEachIndexed { i, run ->
                intervals[i * 4] = run.from
                intervals[i * 4 + 1] = run.until
                intervals[i * 4 + 2] = run.start
                intervals[i * 4 + 3] = run.end
            }
            val blocks = IntArray(projection.blocks.size * 4)
            projection.blocks.forEachIndexed { i, block ->
                blocks[4 * i] = block.index
                blocks[4 * i + 1] = block.origin
                blocks[4 * i + 2] = block.start
                blocks[4 * i + 3] = block.end
            }
            VisibleFile(id, projection.text, intervals, blocks, projection.objects, projection.speechOmissions).also {
                publish("mask-$mask", Json.encodeToString(it))
            }
        }
        return Prepared(SourceAddress(id, mask, record.text.length), record, view)
    }

    private fun progressKey(spine: SourceSpine) = "counts-" + sourceKey(identity, Json.encodeToString(spine))

    fun sentenceCounts(spine: SourceSpine): IntArray? =
        read<IntArray>(progressKey(spine))?.takeIf { it.size == spine.files.size && it.all { n -> n >= 0 } }

    fun addresses(key: String): List<SourceAddress>? = read("book-$key")

    fun load(index: Int, address: SourceAddress): IndexedSource? {
        val raw = read<LogicalFile>("text-${address.logical}") ?: return null
        if (raw.index != index) return null
        val view = read<VisibleFile>("mask-${address.visible}") ?: return null
        if (view.logical != address.logical) return null
        return restore(address, raw, view)
    }

    private fun restore(address: SourceAddress, raw: LogicalFile, view: VisibleFile): IndexedSource {
        val logical = SourceText.restore(raw.index, raw.text, raw.ends, raw.sentences)
        val runs = view.intervals
        val blocks = view.blocks
        require(runs.size % 4 == 0 && blocks.size % 4 == 0)
        return IndexedSource(address, logical, raw.anchors, ConditionalSource.Projection(view.text,
            List(runs.size / 4) { i -> HtmlSourceRun(runs[4*i], runs[4*i+1], runs[4*i+2], runs[4*i+3]) },
            List(blocks.size / 4) { i ->
                ConditionalSource.Block(blocks[4*i], blocks[4*i+1], blocks[4*i+2], blocks[4*i+3])
            }, view.objects, view.speechOmissions), raw.rules.takeIf { it.isNotEmpty() }?.let { rules ->
                SpeechMask(rules.map { SourceMedia.Condition(it.query, it.parent, false) },
                    raw.outcomes(bounds, input.dark))
            })
    }

    private fun pageKey(address: SourceAddress) = "pages-" + sourceKey("bindings-2",
        address.logical, address.visible, input.styleConfigHash.toString(), LATEST_PAGE_CACHE_VERSION.toString()
    )

    suspend fun pageMap(index: Int, address: SourceAddress, pages: List<Page>): SourcePageMap? {
        val key = pageKey(address)
        val source = load(index, address) ?: return null
        val projected = projectSourcePages(source, pages) ?: return null
        publish(key, Json.encodeToString(projected))
        return projected
    }

    fun cachedPages(address: SourceAddress): SourcePageMap? = read(pageKey(address))

    private inline fun <reified T> read(name: String): T? = try {
        require('/' !in name && '\\' !in name)
        // Bind each payload to its key. Valid JSON copied from a different
        // layout, partial records and earlier unsealed files are cache misses.
        File(root, name).bufferedReader().use { reader ->
            val digest = reader.readLine()
            val payload = reader.readText()
            if (digest == sourceKey(name, payload)) Json.decodeFromString<T>(payload) else null
        }
    } catch (_: IOException) {
        null
    } catch (_: kotlinx.serialization.SerializationException) {
        null
    }

    private suspend fun publish(name: String, value: String) {
        coroutineContext.ensureActive()
        root.mkdirs()
        val temp = File.createTempFile("pending", ".tmp", root)
        try {
            temp.bufferedWriter().use { writer ->
                writer.write(sourceKey(name, value))
                writer.newLine()
                writer.write(value)
            }
            coroutineContext.ensureActive()
            Files.move(temp.toPath(), File(root, name).toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }
}

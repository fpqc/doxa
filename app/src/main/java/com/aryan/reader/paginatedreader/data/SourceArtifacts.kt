package com.aryan.reader.paginatedreader.data

import androidx.compose.ui.unit.Constraints
import com.aryan.reader.applyBookReplacementsToHtmlDocument
import com.aryan.reader.epub.SourceDocument
import com.aryan.reader.epub.SourceSpine
import com.aryan.reader.epub.indexSource
import com.aryan.reader.epub.stream.SourceText
import com.aryan.reader.paginatedreader.ConditionalSource
import com.aryan.reader.paginatedreader.HtmlSourceRun
import com.aryan.reader.paginatedreader.SourceMedia
import com.aryan.reader.shared.ReaderBookReplacementPreferencesJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jsoup.Jsoup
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
internal data class SourceAddress(val logical: String, val visible: String)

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
private data class VisibleFile(val logical: String, val text: String, val intervals: IntArray)

internal data class IndexedSource(
    val address: SourceAddress, val logical: SourceText, val anchors: Map<String, Int>,
    val visible: ConditionalSource.Projection
)

/** The ordered manifest is published last. No partially assembled book is readable. */
internal class SourceArtifacts(cache: File, bookId: String, private val input: BookProcessingInput) {
    private val root = File(cache, "source-stream/$LATEST_PROCESSING_VERSION/${sourceKey(bookId)}")
    private val sheets = input.bookCss.values.toList()
    private val preferences = ReaderBookReplacementPreferencesJson.decodeOrEmpty(input.bookReplacementPreferencesJson)
    private val identity = sourceKey(bookId, LATEST_PROCESSING_VERSION.toString(), "quotes-1",
        input.bookLanguage, input.bookReplacementFileId, input.bookReplacementPreferencesJson,
        *sheets.toTypedArray())
    private val bounds = Constraints(maxWidth = input.constraintsMaxWidth, maxHeight = input.constraintsMaxHeight)

    suspend fun prepare(
        spine: SourceSpine, directory: File, workers: Int, current: suspend () -> Boolean
    ): String? = coroutineScope {
        require(workers > 0)
        val base = directory.canonicalFile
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
                    prepareFile(file, path.readText(), if (files.size == 1) workers else 1)
                }
            }.awaitAll()
        }
        ensureActive()
        if (!current()) return@coroutineScope null
        val manifest = Json.encodeToString(ordered)
        val key = sourceKey(identity, Json.encodeToString(spine), manifest)
        publish("book-$key", manifest)
        key
    }

    private suspend fun prepareFile(file: SourceDocument, html: String, workers: Int): SourceAddress {
        val id = sourceKey(identity, file.index.toString(), file.path, html)
        val cached = read<LogicalFile>("text-$id")
        var source: ConditionalSource? = null
        fun compile(): ConditionalSource {
            val document = Jsoup.parse(html, file.path)
            document.outputSettings().prettyPrint(false)
            document.select("math").forEach { math ->
                val placeholder = org.jsoup.nodes.Element("math-placeholder")
                if (math.hasAttr("id")) placeholder.attr("id", math.id())
                math.replaceWith(placeholder)
            }
            applyBookReplacementsToHtmlDocument(document, preferences, input.bookReplacementFileId)
            return ConditionalSource.compile(document.outerHtml(), sheets, input.bookLanguage)
        }
        val record = cached ?: run {
            val parsed = compile()
            source = parsed
            val logical = indexSource(file.index, input.bookLanguage, parsed.text, 65536, workers)
            val triples = IntArray(logical.sentences.size * 3)
            logical.sentences.forEachIndexed { i, sentence ->
                triples[i * 3] = sentence.block
                triples[i * 3 + 1] = sentence.range.start.offset
                triples[i * 3 + 2] = sentence.range.endExclusive
            }
            LogicalFile(file.index, parsed.text, parsed.anchors, logical.blocks.map { it.endExclusive }.toIntArray(),
                triples, parsed.conditions.map { Rule(it.query, it.parent) }).also {
                publish("text-$id", Json.encodeToString(it))
            }
        }
        val outcomes = record.outcomes(bounds, input.dark).joinToString("") { if (it) "1" else "0" }
        val mask = sourceKey(id, outcomes)
        if (read<VisibleFile>("mask-$mask") == null) {
            val projection = (source ?: compile()).project(bounds, input.dark)
            val intervals = IntArray(projection.runs.size * 4)
            projection.runs.forEachIndexed { i, run ->
                intervals[i * 4] = run.from
                intervals[i * 4 + 1] = run.until
                intervals[i * 4 + 2] = run.start
                intervals[i * 4 + 3] = run.end
            }
            publish("mask-$mask", Json.encodeToString(VisibleFile(id, projection.text, intervals)))
        }
        return SourceAddress(id, mask)
    }

    fun addresses(key: String): List<SourceAddress>? = read("book-$key")

    fun load(index: Int, address: SourceAddress): IndexedSource? {
        val raw = read<LogicalFile>("text-${address.logical}") ?: return null
        if (raw.index != index) return null
        val view = read<VisibleFile>("mask-${address.visible}") ?: return null
        if (view.logical != address.logical) return null
        val logical = SourceText.restore(index, raw.text, raw.ends, raw.sentences)
        val runs = view.intervals
        require(runs.size % 4 == 0)
        return IndexedSource(address, logical, raw.anchors, ConditionalSource.Projection(view.text,
            List(runs.size / 4) { i -> HtmlSourceRun(runs[4*i], runs[4*i+1], runs[4*i+2], runs[4*i+3]) }))
    }

    private inline fun <reified T> read(name: String): T? = try {
        require('/' !in name && '\\' !in name)
        Json.decodeFromString<T>(File(root, name).readText())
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
            temp.writeText(value)
            coroutineContext.ensureActive()
            Files.move(temp.toPath(), File(root, name).toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }
}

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
package io.github.fpqc.doxa.epubreader

import timber.log.Timber
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import io.github.fpqc.doxa.applyBookReplacementsToHtmlDocument
import io.github.fpqc.doxa.shared.READER_SEARCH_BLOCK_BOUNDARY_TAGS
import io.github.fpqc.doxa.shared.READER_SEARCH_SKIPPED_TAGS
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferences
import io.github.fpqc.doxa.shared.SearchResult
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.contentFilePath
import io.github.fpqc.doxa.shared.readerSearchMatchQuote
import io.github.fpqc.doxa.shared.readerWordStartMatchOffsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.io.File
import kotlin.math.max
import kotlin.math.min

private const val EPUB_SEARCH_WINDOW_CHARS = 32_768
private const val EPUB_SEARCH_SNIPPET_RADIUS = 35
private const val EPUB_SEARCH_MAX_OVERLAP_CHARS = 4_096

/** Scan each chapter with bounded overlap. Both native modes resolve the same ordinal and quote. */
fun createEpubSearcher(
    epubBook: EpubBook,
    replacementPreferences: () -> ReaderBookReplacementPreferences = { ReaderBookReplacementPreferences() },
    replacementFileId: String? = null,
    nativeText: (suspend (Int) -> List<String>?)? = null,
): suspend (String) -> List<SearchResult> = { query ->
    withContext(Dispatchers.Default) {
        val searchQuery = query.trim()
        if (searchQuery.isBlank()) {
            return@withContext emptyList()
        }

        val results = mutableListOf<SearchResult>()
        val hasQuoteRules = nativeText != null && epubBook.css.values.any {
            it.contains("open-quote", true) || it.contains("close-quote", true)
        }
        var incomplete = false
        epubBook.chapters.forEachIndexed { chapterIndex, chapter ->
            currentCoroutineContext().ensureActive()
            try {
                val htmlFile = File(epubBook.extractionBasePath, chapter.contentFilePath())
                if (!htmlFile.exists()) return@forEachIndexed

                val doc = Jsoup.parse(htmlFile, "UTF-8")
                doc.select("script").remove()
                // Native paragraphs already contain generated text. Use their exact
                // characters for quote-bearing chapters, including ordinal and context.
                if (nativeText != null && (hasQuoteRules || doc.getElementsByTag("q").isNotEmpty() ||
                        doc.select("style").any { it.data().contains("-quote", true) })) {
                    val paragraphs = nativeText(chapterIndex)
                    if (!paragraphs.isNullOrEmpty()) {
                        var ordinal = 0
                        for (text in paragraphs) {
                            val window = EpubSearchWindow(searchQuery, chapterIndex, chapter.title, ordinal, results)
                            window.visit(TextNode(text))
                            window.finish()
                            ordinal = window.occurrenceIndex
                        }
                        return@forEachIndexed
                    }
                }
                // The reader renders replacements, so search must see the same
                // text; otherwise every hit after a replaced phrase is offset.
                applyBookReplacementsToHtmlDocument(
                    document = doc,
                    preferences = replacementPreferences(),
                    fileId = replacementFileId,
                )
                val window = EpubSearchWindow(searchQuery, chapterIndex, chapter.title, 0, results)
                doc.body().childNodes().forEach(window::visit)
                window.finish()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                incomplete = true
                Timber.e(e, "Failed to search in chapter $chapterIndex")
            } catch (e: OutOfMemoryError) {
                incomplete = true
                Timber.e(e, "Skipping search in chapter $chapterIndex after running out of memory")
            }
        }
        check(!incomplete) { "Could not search every chapter" }
        results
    }
}

private class EpubSearchWindow(
    private val query: String,
    private val chapterIndex: Int,
    private val chapterTitle: String,
    initialOccurrenceIndex: Int,
    private val results: MutableList<SearchResult>
) {
    private val buffer = StringBuilder()
    private val overlapChars = (query.length + EPUB_SEARCH_SNIPPET_RADIUS)
        .coerceIn(EPUB_SEARCH_SNIPPET_RADIUS * 2, EPUB_SEARCH_MAX_OVERLAP_CHARS)
    private var lastAppendedWasWhitespace = true
    private var previousCharBeforeBuffer: Char? = null

    var occurrenceIndex: Int = initialOccurrenceIndex
        private set

    fun visit(node: Node) {
        when (node) {
            is TextNode -> appendNormalizedText(node.wholeText)
            is Element -> {
                val tagName = node.tagName().lowercase()
                if (tagName in READER_SEARCH_SKIPPED_TAGS) return

                if (tagName == "br") {
                    appendNormalizedWhitespace()
                    return
                }

                node.childNodes().forEach(::visit)
                if (tagName in READER_SEARCH_BLOCK_BOUNDARY_TAGS) {
                    appendNormalizedWhitespace()
                }
            }
            else -> node.childNodes().forEach(::visit)
        }
    }

    fun finish() {
        scanBuffer(buffer.length)
        buffer.clear()
        previousCharBeforeBuffer = null
    }

    private fun appendNormalizedText(text: String) {
        text.forEach { char ->
            if (char.isWhitespace()) {
                appendNormalizedWhitespace()
            } else {
                buffer.append(char)
                lastAppendedWasWhitespace = false
                trimScannedPrefixIfNeeded()
            }
        }
    }

    private fun appendNormalizedWhitespace() {
        if (buffer.isEmpty() || lastAppendedWasWhitespace) {
            lastAppendedWasWhitespace = true
            return
        }
        buffer.append(' ')
        lastAppendedWasWhitespace = true
        trimScannedPrefixIfNeeded()
    }

    private fun trimScannedPrefixIfNeeded() {
        if (buffer.length < EPUB_SEARCH_WINDOW_CHARS) return

        val scanEndExclusive = (buffer.length - overlapChars).coerceAtLeast(0)
        if (scanEndExclusive <= 0) return

        scanBuffer(scanEndExclusive)
        previousCharBeforeBuffer = buffer[scanEndExclusive - 1]
        buffer.delete(0, scanEndExclusive)
    }

    private fun scanBuffer(scanEndExclusive: Int) {
        readerWordStartMatchOffsets(
            text = buffer,
            query = query,
            fromIndex = 0,
            endIndex = scanEndExclusive,
            charBeforeText = previousCharBeforeBuffer,
        ).forEach(::addSearchResult)
    }

    private fun addSearchResult(matchStart: Int) {
        val snippetStart = max(0, matchStart - EPUB_SEARCH_SNIPPET_RADIUS)
        val snippetEnd = min(buffer.length, matchStart + query.length + EPUB_SEARCH_SNIPPET_RADIUS)
        val rawSnippet = buffer.substring(snippetStart, snippetEnd)
        val highlightStart = matchStart - snippetStart
        val highlightEnd = highlightStart + query.length
        val annotatedSnippet = buildAnnotatedString {
            append(rawSnippet)
            addStyle(
                style = SpanStyle(fontWeight = FontWeight.Bold),
                start = highlightStart,
                end = highlightEnd
            )
        }

        results.add(
            SearchResult(
                locationInSource = chapterIndex,
                locationTitle = chapterTitle,
                snippet = annotatedSnippet,
                query = query,
                occurrenceIndexInLocation = occurrenceIndex,
                chunkIndex = 0, // Required by the shared result model. Native locations are chapter-relative.
                matchQuote = readerSearchMatchQuote(buffer, matchStart, query.length),
            )
        )
        occurrenceIndex++
    }
}

@Composable
internal fun EpubReaderSearchEffects(
    session: EpubSearchSession,
    focusRequester: FocusRequester,
    pager: PagerState,
    paginated: Boolean,
) {
    DisposableEffect(session) { onDispose { session.close() } }
    val active = session.state.isSearchActive
    LaunchedEffect(session, active, session.autoFocus) {
        if (active && session.autoFocus) {
            delay(100)
            focusRequester.requestFocus()
        }
    }
    // A cancelled swipe leaves the selected passage available to reopen.
    LaunchedEffect(session, pager, session.readingSpread, paginated) {
        if (session.readingSpread == null) return@LaunchedEffect
        if (!paginated) session.close()
        else snapshotFlow { pager.settledPage }.collect { session.settleReading(it) }
    }
    LaunchedEffect(session, pager, active, paginated) {
        if (active && paginated) {
            pager.interactionSource.interactions.collect { interaction ->
                if (interaction is DragInteraction.Start) session.interrupt()
            }
        }
    }
}

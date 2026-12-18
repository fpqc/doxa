package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.shared.SourceMatch
import io.github.fpqc.doxa.paginatedreader.data.LayoutSources
import io.github.fpqc.doxa.shared.SearchResult
import io.github.fpqc.doxa.shared.readerSearchMatchQuote
import io.github.fpqc.doxa.shared.readerWordStartMatchOffsets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Both modes search the projected blocks. Ordinals span the entire document,
 * including when two TOC entries begin in the same paragraph. */
internal suspend fun LayoutSources.searchVisible(raw: String): List<SearchResult> = withContext(Dispatchers.Default) {
    val query = raw.trim()
    if (query.isEmpty()) return@withContext emptyList()
    val results = mutableListOf<SearchResult>()
    val sections = toc()
    for (file in documents) {
        val index = file.index
        val source = requireNotNull(source(index))
        val view = source.visible
        var ordinal = 0
        for (block in view.blocks) {
            ensureActive()
            val text = StringBuilder()
            val positions = IntArray(block.end - block.start)
            for (at in block.start until block.end) {
                val ch = view.text[at]
                if (ch.isWhitespace() && (text.isEmpty() || text.last() == ' ')) continue
                positions[text.length] = at
                text.append(if (ch.isWhitespace()) ' ' else ch)
            }
            for (match in readerWordStartMatchOffsets(text, query)) {
                val at = positions[match]
                val last = positions[match + query.length - 1]
                val found = view.runs.binarySearchBy(at) { it.start }
                val run = view.runs[if (found >= 0) found else -found - 2]
                val offset = run.source(at, at + 1)?.first ?: run.from
                val left = maxOf(0, match - 35)
                val right = minOf(text.length, match + query.length + 35)
                val snippet = buildAnnotatedString {
                    append(text.substring(left, right))
                    addStyle(SpanStyle(fontWeight = FontWeight.Bold), match - left, match - left + query.length)
                }
                results += SearchResult(
                    index, sections.active(SourcePoint(index, offset))?.title ?: file.title,
                    snippet, query, ordinal++, 0, readerSearchMatchQuote(text, match, query.length),
                    SourceMatch(offset, last - at + 1, block.index, block.origin + at - block.start, source.address.visible)
                )
            }
        }
    }
    results
}

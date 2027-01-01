package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import io.github.fpqc.doxa.applyBookReplacementsToHtmlDocument
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.epub.contentFilePath
import io.github.fpqc.doxa.loadBookReplacementPreferences
import io.github.fpqc.doxa.paginatedreader.*
import io.github.fpqc.doxa.shared.ReaderLocator
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import timber.log.Timber

/** One per open book. Keep generation 37 on disk and in sync snapshots. Rebuild
 * both views from the same HTML, independent of page cache lifetime or eviction. */
class EpubQuoteMigration(
    private val book: EpubBook,
    context: Context,
    private val bookId: String?,
) {
    private val app = context.applicationContext
    private val lock = Mutex()
    private val chapters = mutableMapOf<Int, QuotationOffsets?>()
    private val cssQuotes by lazy { book.css.values.any { it.contains("open-quote", true) || it.contains("close-quote", true) } }

    private suspend fun chapter(index: Int): QuotationOffsets? = lock.withLock {
        if (index in chapters) return chapters[index]
        val offsets = withContext(Dispatchers.Default) {
            try {
                build(index)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Keeping original quotation anchors for chapter %d", index)
                null
            }
        }
        chapters[index] = offsets
        offsets
    }

    private fun build(index: Int): QuotationOffsets? {
        val chapter = book.chapters.getOrNull(index) ?: return null
        val html = chapter.htmlContent.ifBlank {
            File(book.extractionBasePath, chapter.contentFilePath()).readText()
        }
        if (!html.contains("<q", true) && !cssQuotes &&
            !html.contains("open-quote", true) && !html.contains("close-quote", true)) return null

        val document = Jsoup.parse(html)
        applyBookReplacementsToHtmlDocument(document, loadBookReplacementPreferences(app), bookId)
        val source = document.outerHtml()
        val metrics = app.resources.displayMetrics
        val size = Constraints(maxWidth = metrics.widthPixels, maxHeight = metrics.heightPixels)
        val density = Density(app)
        fun parse(css: String, path: String?) =
            CssParser.parse(css, path, 16f, density.density, size, false, adaptThemeColors = false).rules
        val rules = book.css.entries.fold(parse(UserAgentStylesheet.default, null)) { acc, (path, css) ->
            acc.merge(parse(css, path))
        }
        fun layout(legacy: Boolean) = androidHtmlToSemanticBlocks(
            source, rules, TextStyle(fontSize = 16.sp), chapter.absPath, book.extractionBasePath,
            density, emptyMap(), size, legacyQuotes = legacy, bookLanguage = book.language
        )
        return QuotationOffsets.between(layout(true), layout(false))
    }

    // Authored offsets are resolved by SourceLanding after pagination. Only the
    // chapter is needed here, and the offset is never a legacy quotation anchor.
    internal suspend fun opening(
        stored: Locator?, seed: SourcePoint?, highlightsJson: String?, bookmarksJson: String?,
    ): QuoteOpening = withContext(Dispatchers.Default) {
        val point = seed?.let { Locator(it.sourceIndex, 0, 0) } ?: stored?.let { restore(it) }
        QuoteOpening(point, AnnotationRecords(readHighlights(highlightsJson), readBookmarks(bookmarksJson)))
    }

    internal suspend fun readHighlights(json: String?): List<UserHighlight> = withContext(Dispatchers.Default) {
        val items = json?.let(::parseHighlightsJson) ?: loadHighlightsFromPrefs(app, book.title)
        highlights(items, saving = false)
    }

    internal suspend fun readBookmarks(json: String?): Set<Bookmark> = withContext(Dispatchers.Default) {
        bookmarks(loadBookmarks(app, book.title, book.chapters, json), saving = false)
    }

    suspend fun restore(point: Locator): Locator =
        chapter(point.chapterIndex)?.position(point) ?: point

    suspend fun store(point: Locator): Locator =
        chapter(point.chapterIndex)?.reversed()?.position(point) ?: point

    private suspend fun convert(index: Int, raw: String, locator: ReaderLocator, saving: Boolean): ReaderLocator? {
        if (locator.sourceAddress) return null
        val offsets = chapter(index) ?: return null
        return (if (saving) offsets.reversed() else offsets).annotation(locator.copy(cfi = raw))
    }

    suspend fun highlights(items: List<UserHighlight>, saving: Boolean) = items.map { item ->
        val fallback = item.locator.textQuote.isNullOrBlank()
        val locator = if (fallback) item.locator.copy(textQuote = item.text) else item.locator
        val next = convert(item.chapterIndex, item.cfi, locator, saving)
        if (next?.cfi == null) item else item.copy(
            cfi = requireNotNull(next.cfi),
            locator = if (fallback) next.copy(textQuote = item.locator.textQuote) else next,
            text = if (fallback) next.textQuote ?: item.text else item.text
        )
    }

    suspend fun bookmarks(items: Set<Bookmark>, saving: Boolean) = items.map { item ->
        val next = convert(item.chapterIndex, item.cfi, item.locator, saving)
        if (next?.cfi == null) item else item.copy(cfi = requireNotNull(next.cfi), locator = next)
    }.toSet()
}

internal data class QuoteOpening(
    val position: Locator?,
    val records: AnnotationRecords,
)

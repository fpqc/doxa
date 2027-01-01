package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.paginatedreader.*
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.reader.ReaderTypographyLayer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EpubQuoteMigrationTest {
    private val context = RuntimeEnvironment.getApplication()
    private val html = "<p>Read <q>Alpha</q>. Next word.</p>"
    private val book = EpubBook(
        fileName = "test.epub", title = "Test", author = "", language = "en", coverImage = null,
        chapters = listOf(EpubChapter(
            chapterId = "c", absPath = "test.xhtml", title = "Test", htmlFilePath = "test.xhtml",
            plainTextContent = "", htmlContent = html
        )),
        extractionBasePath = context.cacheDir.path
    )

    @Test fun coldOpenAndSecondReopenKeepTheSameWord() = runBlocking {
        val old = Locator(0, 0, 12)
        val expected = Locator(0, 0, 14)
        val first = EpubQuoteMigration(book, context, "test")
        assertEquals(expected, first.restore(old))
        val stored = first.store(expected)
        assertEquals(old, stored)
        assertEquals(expected, EpubQuoteMigration(book, context, "test").restore(stored))
    }

    @Test fun openingKeepsAuthoredOffsetsOutOfLegacyQuoteConversion() = runBlocking {
        val migration = EpubQuoteMigration(book, context, "test")
        val old = Locator(0, 0, 12)
        val legacy = migration.opening(old, null, "[]", "[]")
        assertEquals(Locator(0, 0, 14), legacy.position)
        val authored = migration.opening(old, io.github.fpqc.doxa.epub.SourcePoint(0, 12), "[]", "[]")
        assertEquals(Locator(0, 0, 0), authored.position)
        assertNull(migration.opening(null, null, "[]", "[]").position)
    }

    @Test fun openingAndLateSnapshotsUseTheSameBookAndOnlyMissingDataFallsBack() = runBlocking {
        val migration = EpubQuoteMigration(book, context, "test")
        val mark = Bookmark("bookmark", "Test", null, "Alpha", null, null, 0)
        val note = UserHighlight("id", "highlight", "Alpha", HighlightColor.YELLOW, 0)
        val pins = bookmarksToJson(listOf(mark))
        val marks = highlightsToJson(listOf(note))
        saveHighlightsToPrefs(context, book.title, listOf(note))
        val opening = migration.opening(null, null, null, pins)
        assertEquals("Alpha", opening.records.highlights.single().text)
        assertEquals("Test", opening.records.bookmarks.single().chapterTitle)
        assertEquals(migration.readHighlights(marks), opening.records.highlights)
        assertEquals(migration.readBookmarks(pins), opening.records.bookmarks)
        assertEquals(AnnotationRecords(), migration.opening(null, null, "[]", "[]").records)
    }

    @Test fun nativeParagraphKeepsSearchSelectionAndSpeechTogetherAcrossClosingMark() = runBlocking {
        val size = Constraints(maxWidth = 400, maxHeight = 800)
        val style = TextStyle(fontSize = 16.sp)
        val blocks = androidHtmlToSemanticBlocks(
            html, CssParser.parse(UserAgentStylesheet.default, null, 16f, 1f, size, false).rules,
            style, "test.xhtml", "", Density(1f), emptyMap(), size
        )
        val styled = ContentStyler(style, emptyMap(), Density(1f), false, Color.White, Color.Black,
            "test.xhtml", "", ReaderTypographyLayer()).style(blocks)
        val paragraph = styled.filterIsInstance<ParagraphBlock>().single()
        val text = paragraph.content.text
        assertEquals("Read “Alpha”. Next word.", text)
        val index = requireNotNull(EpubChapterTextIndex.of(0, blocks))
        val anchor = requireNotNull(index.anchorForSelection(
            paragraph.blockIndex, paragraph.cfi, 0, 6, paragraph.blockIndex, paragraph.cfi, 0, 18))
        val query = "Alpha”. Next"
        assertEquals(query, text.substring(anchor.absoluteStart, anchor.absoluteEnd))
        val speech = streamSpeech(html, listOf(Page(styled)))
        assertEquals(14, speech.last().startOffsetInSource + speech.last().text.indexOf("Next"))
        File(context.cacheDir, "test.xhtml").writeText(html)
        val hit = createEpubSearcher(book, nativeText = { listOf(text) })(query).single()
        for (runs in listOf(readerSearchTextBlocks(styled), readerSearchTextBlocksFromSemanticBlocks(blocks))) {
            val target = readerSearchTarget(runs, query, hit.occurrenceIndexInLocation, hit.matchQuote)
            assertEquals(6, target?.charOffsetInSource)
        }
        val saved = ReaderLocator(chapterIndex = 0, blockIndex = 0, startOffset = 5,
            endOffset = 16, textQuote = "Alpha. Next", charOffset = 5, cfi = "${paragraph.cfi}:5")
        val item = UserHighlight("h", requireNotNull(saved.cfi), "Alpha. Next", HighlightColor.YELLOW, 0, locator = saved)
        val converter = EpubQuoteMigration(book, context, "test")
        val active = converter.highlights(listOf(item), saving = false)
        assertEquals(6, active.single().locator.startOffset)
        assertEquals(18, active.single().locator.endOffset)
        assertEquals(query, active.single().locator.textQuote)
        val restored = requireNotNull(index.anchorFor(active.single()))
        assertEquals(6, restored.absoluteStart)
        assertEquals(18, restored.absoluteEnd)
        val legacy = item.copy(locator = saved.copy(textQuote = null))
        val translated = converter.highlights(listOf(legacy), saving = false)
        assertEquals(query, translated.single().text)
        assertEquals(listOf(legacy), converter.highlights(translated, saving = true))
        assertEquals(listOf(item), converter.highlights(active, saving = true))
    }
}

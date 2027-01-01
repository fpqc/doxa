package io.github.fpqc.doxa.epub

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import io.github.fpqc.doxa.paginatedreader.*
import io.github.fpqc.doxa.epubreader.EpubSearchSession
import io.github.fpqc.doxa.epubreader.searchVisible
import io.github.fpqc.doxa.epubreader.AnnotationSession
import io.github.fpqc.doxa.epubreader.AnnotationRecords
import io.github.fpqc.doxa.epubreader.AnnotationWrites
import io.github.fpqc.doxa.epubreader.storeAnnotation
import io.github.fpqc.doxa.epubreader.sourceAddress
import io.github.fpqc.doxa.epubreader.showAnnotation
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.EpubAnnotationSerializer
import io.github.fpqc.doxa.shared.EpubBookmark
import io.github.fpqc.doxa.shared.UserHighlight
import io.github.fpqc.doxa.shared.HighlightColor
import io.github.fpqc.doxa.paginatedreader.data.BookProcessingInput
import io.github.fpqc.doxa.paginatedreader.data.SourceArtifacts
import io.github.fpqc.doxa.paginatedreader.data.projectSourcePages
import io.github.fpqc.doxa.paginatedreader.data.locate
import io.github.fpqc.doxa.paginatedreader.data.point
import io.github.fpqc.doxa.paginatedreader.data.LayoutSources
import io.github.fpqc.doxa.paginatedreader.data.CapturedPosition
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceBindingTest {
    @get:Rule val temp = TemporaryFolder()
    private val file = SourceDocument(0, "body.xhtml", "Test")
    private val spine = SourceSpine(listOf(file), listOf("plate", "tail").map {
        EpubTocEntry(it, file.path, it, 0)
    })
    private val input = BookProcessingInput(emptyList(), UserAgentStylesheet.default, emptyMap(),
        16f, 1f, 400, 480, bookLanguage = "en", sourceSpine = spine)

    private suspend fun layout(dir: File, html: String): List<Page> {
        val bounds = Constraints(maxWidth = 400, maxHeight = 480)
        val density = Density(1f)
        val style = TextStyle(fontSize = 16.sp, color = Color.Black)
        val ua = CssParser.parse(UserAgentStylesheet.default, null, 16f, 1f, bounds, false)
        val blocks = androidHtmlToSemanticBlocks(html, ua.rules, style, file.path, dir.path,
            density, emptyMap(), bounds, bookLanguage = "en", media = SourceMedia())
        val styler = SharedContentStyler(style, emptyMap(), density, false, Color.White, Color.Black,
            applyThemeToSvg = { it }, embedImagesInSvg = { it })
        return styler.style(blocks).map { Page(listOf(it)) }
    }

    @Test fun authoredSelectionAndBookmarkDoNotFollowAHiddenDuplicate() = runBlocking {
        val dir = temp.newFolder()
        val cache = temp.newFolder()
        File(dir, file.path).writeText("""<p class="wide">Same</p><p>Same</p><p><q>Tail</q></p>""")
        suspend fun projected(width: Int) = requireNotNull(LayoutSources(cache, "annotations",
            input.copy(constraintsMaxWidth = width, bookCss = mapOf("style" to
                "@media (max-width: 400px) { p.wide { display: none } }")), dir).source(0))
        val wide = projected(600)
        val narrow = projected(300)
        val text = wide.visible.text
        fun save(start: Int, end: Int) = requireNotNull(wide.storeAnnotation(
            ReaderLocator(chapterIndex = 0, startOffset = start, endOffset = end), false))
        val quote = text.indexOf("“")
        assertTrue(quote >= 0)
        val generated = save(quote, quote + 1)
        assertEquals(generated.startOffset, generated.endOffset)
        assertEquals(narrow.visible.text.indexOf("“"), narrow.showAnnotation(generated, "outer")?.startOffset)
        assertNull(narrow.showAnnotation(generated.copy(textQuote = "x"), "outer"))
        val hidden = save(0, 4)
        val visible = save(text.lastIndexOf("Same"), text.length)
        assertNull(narrow.showAnnotation(hidden, "old"))
        val restored = requireNotNull(narrow.showAnnotation(visible, "old"))
        assertEquals(0, restored.startOffset)
        assertEquals(narrow.visible.text, restored.textQuote)
        assertEquals(text.length, wide.showAnnotation(visible, "old")?.endOffset)
        val target = wide.visible.blocks[1]
        val bookmark = requireNotNull(wide.storeAnnotation(ReaderLocator(chapterIndex = 0,
            blockIndex = target.index, charOffset = target.origin + 2), true))
        val marker = EpubBookmark("outer", "Test", snippet = "Same", pageInChapter = null,
            totalPagesInChapter = null, chapterIndex = 0, locator = bookmark)
        val note = UserHighlight("id", "outer", "Same", HighlightColor.YELLOW, 0, "note", locator = hidden)
        with(EpubAnnotationSerializer) {
            val saved = parseBookmarksJson(bookmarksToJson(listOf(marker))).single()
            assertEquals(bookmark.cfi, saved.locator.cfi)
            assertEquals(bookmark.startOffset, saved.locator.startOffset)
            val savedNote = parseHighlightsJson(highlightsToJson(listOf(note))).single()
            assertEquals("note", savedNote.note)
            assertEquals("outer", savedNote.cfi)
            assertTrue(savedNote.locator.sourceAddress)
            assertNull(narrow.showAnnotation(savedNote.locator, savedNote.cfi))
            assertEquals("Same", wide.showAnnotation(savedNote.locator, savedNote.cfi)?.textQuote)
        }
        assertNull(bookmark.blockIndex)
        assertEquals(narrow.visible.blocks.first().index, narrow.showAnnotation(bookmark, "old")?.blockIndex)
        assertEquals(2, narrow.showAnnotation(bookmark, "old")?.charOffset)
    }

    @Test fun deletingVisibleMarkAndExportingAfterRotationPreservesHiddenNote() = runBlocking {
        val dir = temp.newFolder()
        val cache = temp.newFolder()
        File(dir, file.path).writeText("""<p class="wide">Same</p><p>Same</p>""")
        fun projection(width: Int) = LayoutSources(cache, "rotated", input.copy(constraintsMaxWidth = width,
            bookCss = mapOf("style" to "@media (max-width: 400px) { p.wide { display: none } }")), dir)
        val wide = projection(600)
        val narrow = projection(300)
        val writes = mutableListOf<AnnotationRecords>()
        val session = AnnotationSession(AnnotationRecords(), AnnotationWrites(this)) { _, next -> writes += next }
        session.attach(wide)
        val blocks = requireNotNull(wide.source(0)).visible.blocks
        for (block in blocks) {
            val id = block.index.toString()
            session.highlights += UserHighlight(id, id, "Same", HighlightColor.GREEN, 0, note = id,
                locator = ReaderLocator(chapterIndex = 0, startOffset = block.start, endOffset = block.end))
        }
        session.attach(narrow)
        assertEquals(blocks.last().index.toString(), session.highlights.single().note)
        assertEquals(1, writes.size)
        session.highlights.clear()
        val kept = session.export().single()
        assertTrue(kept.locator.sourceAddress)
        assertEquals(blocks.first().index.toString(), kept.note)
        session.attach(wide)
        assertEquals(kept.id, session.highlights.single().id)
        assertEquals(2, writes.size)
    }

    @Test fun reflowCannotUndoBackOrAChangedSearchSelection() = runBlocking {
        val dir = temp.newFolder()
        val cache = temp.newFolder()
        File(dir, file.path).writeText("<p>Find one.</p><p>Find two.</p>")
        fun layout(width: Int) = LayoutSources(cache, "return", input.copy(constraintsMaxWidth = width), dir)
        val wide = layout(600)
        val narrow = layout(300)
        val hits = wide.searchVisible("find")
        assertEquals(2, hits.size)
        val search = EpubSearchSession(this) { hits }
        search.refresh(wide)
        search.open(ReaderLocator(chapterIndex = 0), null)
        search.draft = "find"
        search.submit()
        yield()
        search.select(0)
        val change = launch(start = CoroutineStart.UNDISPATCHED) { search.refresh(narrow) }
        search.select(1)
        change.join()
        assertEquals(1, search.state.currentSearchResultIndex)
        val rewind = launch(start = CoroutineStart.UNDISPATCHED) { search.refresh(wide) }
        assertEquals(EpubSearchSession.Exit.REWIND, search.leave(collapse = false, moved = true) { launch {} })
        rewind.join()
        assertTrue(search.atOrigin)
        assertNull(search.mark)
        val back = launch(start = CoroutineStart.UNDISPATCHED) { search.refresh(narrow) }
        assertEquals(EpubSearchSession.Exit.LIST, search.leave(collapse = false, moved = false) { error("already returned") })
        back.join()
        assertTrue(search.state.showSearchResultsPanel)
        assertEquals(-1, search.state.currentSearchResultIndex)
        assertNull(search.mark)
        search.close()
    }

    @Test fun searchKeepsSourceIdentityAcrossSectionsAndHiddenDuplicates() = runBlocking {
        val dir = temp.newFolder()
        val cache = temp.newFolder()
        File(dir, file.path).writeText("""<p id="plate">Find early.</p><p class="wide">Find hidden.</p>
            <p>Find again. <span id="tail">Find last.</span></p>""")
        fun layout(width: Int) = LayoutSources(cache, "hits", input.copy(constraintsMaxWidth = width,
            bookCss = mapOf("style" to "@media (max-width: 400px) { p.wide { display: none } }")), dir)
        val wide = layout(600)
        val narrow = layout(300)
        val all = wide.searchVisible("find")
        val hits = narrow.searchVisible("find")
        assertEquals(listOf("plate", "plate", "plate", "tail"), all.map { it.locationTitle })
        assertEquals(listOf(0, 1, 2), hits.map { it.occurrenceIndexInLocation })
        assertEquals(all.last().sourceMatch?.offset, hits.last().sourceMatch?.offset)
        assertNull(narrow.searchTarget(all[1]))
        assertEquals(narrow.searchTarget(hits.last()), narrow.searchTarget(all.last()))
        assertNotEquals(wide.searchTarget(all.last()), narrow.searchTarget(all.last()))
    }

    @Test fun delayedSaveNeedsTheProjectionThatProducedTheBlock() = runBlocking {
        val dir = temp.newFolder()
        val cache = temp.newFolder()
        File(dir, file.path).writeText("""<p>Start</p><p class="wide">Hidden</p><p>Target</p><p>Decoy!</p>""")
        suspend fun projected(width: Int): io.github.fpqc.doxa.paginatedreader.data.IndexedSource {
            val config = input.copy(constraintsMaxWidth = width,
                bookCss = mapOf("style" to "@media (max-width: 400px) { p.wide { display: none } }"))
            val store = SourceArtifacts(cache, "delayed", config)
            val index = requireNotNull(store.prepare(spine, dir, 1) { true })
            return requireNotNull(store.load(0, requireNotNull(store.addresses(index)).single()))
        }
        val wide = projected(600)
        val narrow = projected(300)
        val queued = Locator(0, 2, 1)
        val point = requireNotNull(wide.point(queued))
        assertEquals(wide.logical.text.indexOf("Target") + 1, point.offset)
        assertEquals(point, narrow.point(requireNotNull(narrow.locate(point))))
        assertEquals(Locator(0, 1, 1), narrow.locate(point))
        val reboundTooLate = requireNotNull(narrow.point(queued))
        assertEquals(wide.logical.text.indexOf("Decoy!") + 1, reboundTooLate.offset)
        assertNotEquals(point, reboundTooLate)
        fun layout(width: Int) = LayoutSources(cache, "delayed", input.copy(constraintsMaxWidth = width,
            bookCss = mapOf("style" to "@media (max-width: 400px) { p.wide { display: none } }")), dir)
        val saved = CapturedPosition(layout(600), queued)
        val afterRotation = layout(300)
        assertEquals(reboundTooLate, afterRotation.capture(queued))
        assertEquals(point, saved.point())
        val fraction = requireNotNull(saved.layout.progress(point, false))
        assertEquals(100f * point.offset / wide.logical.text.length, fraction, .001f)
        assertEquals(fraction, afterRotation.progress(point, false))
        assertEquals(100f, afterRotation.progress(point, true))
        assertNull(afterRotation.progress(SourcePoint(9, 0), false))
        assertEquals(Locator(0, 1, 1), saved.project(afterRotation))
        assertNull(afterRotation.capture(Locator(9, 0, 0)))

        val fresh = io.github.fpqc.doxa.epubreader.SourceLanding(null)
        fresh.attach(saved.layout, null, freshPager = true)
        assertEquals(point, fresh.capture(queued)?.point())
        fresh.leave(queued)
        fresh.attach(afterRotation, null, freshPager = true)
        assertFalse(fresh.accepting)
        assertNull(fresh.capture(queued))
        val seeded = io.github.fpqc.doxa.epubreader.SourceLanding(point)
        seeded.attach(saved.layout, null, freshPager = true)
        assertFalse(seeded.accepting)
        val landing = io.github.fpqc.doxa.epubreader.SourceLanding(point)
        landing.attach(saved.layout, null)
        val interrupted = requireNotNull(landing.destination(saved.layout, null))
        assertEquals(queued, interrupted.locator)
        assertNull(landing.capture(queued))
        landing.attach(afterRotation, queued)
        assertFalse(interrupted.complete())
        val current = requireNotNull(landing.destination(afterRotation, queued))
        val target = requireNotNull(current.locator)
        assertEquals(Locator(0, 1, 1), target)
        val earlier = Locator(0, 0, 0)
        assertTrue(current.complete(earlier))
        assertEquals(point, landing.capture(earlier)?.point())
        landing.observe(target)
        assertNotEquals(point, landing.capture(earlier)?.point())
        assertEquals(point, landing.capture(target)?.point())
        landing.leave(target)
        assertNull(landing.capture(target))
        landing.attach(saved.layout, target)
        assertEquals(queued, landing.destination(saved.layout, target)?.locator)
        val missing = io.github.fpqc.doxa.epubreader.SourceLanding(SourcePoint(9, 0))
        missing.attach(saved.layout, null)
        assertFalse(requireNotNull(missing.destination(saved.layout, queued)).complete())
        assertNull(missing.capture(queued))
    }

    @Test fun nestedListPrecedesTheRestOfItsParentOnPageAndInSpeech() = runBlocking {
        val html = """<ol><li><p>Before.</p><ol><li>Nested.</li></ol>
            <p>After.</p></li><li>Next.</li></ol>"""
        val dir = temp.newFolder()
        File(dir, file.path).writeText(html)
        val pages = layout(dir, html)
        val items = pages.flatMap { flattenTextContentBlocksForNavigation(it.content) }
        assertEquals(listOf("Before.", "Nested.", " After.", "Next."), items.map { it.content.text })
        val continuation = items[2] as ListItemBlock
        assertEquals("", continuation.itemMarker)
        assertEquals(items[0].content.length, continuation.startCharOffsetInSource)
        val store = SourceArtifacts(temp.newFolder(), "nested", input)
        val book = requireNotNull(store.complete(spine, dir, { true }) { _, _ -> pages })
        val spans = requireNotNull(book.sentencesOn(0))
        assertTrue(spans.zipWithNext().all { (left, right) -> left.sourceEnd <= right.sourceStart })
    }

    @Test fun invalidPublisherResourceCannotAbortSourcePreparation() {
        val dir = temp.newFolder()
        for (path in listOf("file:///publisher/images/missing.gif", "images/%00invalid.png")) {
            assertNull(AndroidHtmlResourceResolver.resolvePath("OEBPS/body.xhtml", dir.path, path))
        }
    }

    @Test fun illustrationHasAnExactTargetWithoutSpeechAndDoesNotRenumberFollowingText() = runBlocking {
        val dir = temp.newFolder()
        File(dir, "dot.png").writeBytes(Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="))
        val html = """<p>Before.</p><img id="plate" src="dot.png"><p id="tail">After.</p>"""
        File(dir, file.path).writeText(html)
        val pages = layout(dir, html)
        assertEquals(3, pages.size)
        val store = SourceArtifacts(temp.newFolder(), "illustration", input)
        assertNull(store.complete(spine, dir, { true }) { _, _ -> pages.take(1) + pages.last() })
        val book = requireNotNull(store.complete(spine, dir, { true }) { _, _ -> pages })
        assertNull(store.complete(spine, dir, { true }, verifyLayout = true) { _, _ -> null })
        assertNull(store.complete(spine, dir, { true }, verifyLayout = true) { _, _ -> pages.take(1) })
        val merged = pages.flatMap { it.content }
        val rebound = requireNotNull(store.complete(spine, dir, { true }, verifyLayout = true) { _, _ ->
            listOf(Page(merged))
        })
        assertEquals(1, rebound.pageCount)
        assertEquals(0, rebound.pageAt(rebound.toc.rows.last().start))
        val restored = requireNotNull(store.complete(spine, dir, { true }, verifyLayout = true) { _, _ -> pages })
        assertEquals(book.pageCount, restored.pageCount)
        assertEquals(1, book.pageAt(book.toc.rows.first().start))
        assertEquals(2, book.pageAt(book.toc.rows.last().start))
        assertTrue(requireNotNull(book.sentencesOn(1)).isEmpty())
        assertTrue(requireNotNull(book.sentencesOn(2)).isNotEmpty())
    }

    @Test fun missingOrMismatchedArtifactsCannotTurnTextIntoASilentPage() = runBlocking {
        val dir = temp.newFolder()
        val cache = temp.newFolder()
        val html = "<p>One. Two.</p>"
        File(dir, file.path).writeText(html)
        val pages = layout(dir, html)
        val store = SourceArtifacts(cache, "repair", input)
        val book = requireNotNull(store.complete(spine, dir, { true }) { _, _ -> pages })
        val source = requireNotNull(book.source(0))
        val valid = requireNotNull(book.pages(0))
        assertNull(projectSourcePages(source.copy(visible = source.visible.copy(runs = emptyList())), pages))
        assertNull(projectSourcePages(source.copy(logical = source.logical.let {
            io.github.fpqc.doxa.epub.stream.SourceText.restore(0, it.text,
                it.blocks.map { block -> block.endExclusive }.toIntArray(), intArrayOf())
        }), pages))
        val mask = cache.walk().single { it.name.startsWith("mask-") }
        assertTrue(mask.delete())
        assertNull(book.source(0))
        val warm = requireNotNull(store.complete(spine, dir, { true }) { _, _ -> error("unnecessary layout") })
        assertEquals(source.visible, warm.source(0)?.visible)
        val binding = cache.walk().single { it.name.startsWith("pages-") }
        binding.writeText(binding.readLines().first() + "\n" + """{"pages":[[]],"objectPages":{}}""")
        assertNull(warm.sentencesOn(0))
        var calls = 0
        val repaired = requireNotNull(store.complete(spine, dir, { true }) { _, _ -> calls++; pages })
        assertEquals(1, calls)
        assertEquals(valid, repaired.pages(0))
        assertTrue(binding.delete())
        assertNull(store.complete(spine, dir, { true }) { _, _ ->
            assertTrue(mask.delete())
            pages
        })
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun stackedTableBreakKeepsEachRemainingParagraphExactlyOnce() {
        Dispatchers.setMain(kotlinx.coroutines.test.UnconfinedTestDispatcher())
        try {
            runBlocking {
                val density = Density(1f)
                val style = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, color = Color.Black)
                val fonts = createFontFamilyResolver(RuntimeEnvironment.getApplication())
                val provider = SuspendingAndroidBlockMeasurementProvider(
                    TextMeasurer(fonts, density, LayoutDirection.Ltr), Constraints(maxWidth = 400, maxHeight = 480),
                    style, density, 1f)
                fun cell(vararg texts: String) = TableCell(content = texts.map {
                    ParagraphBlock(content = AnnotatedString(it), blockIndex = it.hashCode())
                }, style = CssStyle())
                val rows = listOf(listOf(cell("First", "Second", "Third"))) +
                    List(8) { listOf(cell("A long illustration caption number $it")) }
                val table = TableBlock(rows = rows, blockIndex = 0)
                fun text(block: TableBlock) = block.rows.flatten().flatMap { it.content }
                    .map { (it as ParagraphBlock).content.text }
                val (head, tail) = requireNotNull(provider.split(table, 36))
                assertEquals(listOf("First"), text(head))
                assertEquals(text(table), text(head) + text(tail))
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test fun imageOnlySourceRetainsItsPlaceInTheBook() = runBlocking {
        val dir = temp.newFolder()
        File(dir, "dot.png").writeBytes(Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="))
        val html = """<img id="plate" src="dot.png">"""
        File(dir, file.path).writeText(html)
        val store = SourceArtifacts(temp.newFolder(), "silent", input)
        assertNull(store.complete(spine, dir, { true }) { _, _ -> emptyList() })
        val book = requireNotNull(store.complete(spine, dir, { true }) { _, _ -> layout(dir, html) })
        assertEquals(1, book.pageCount)
        assertEquals(0, book.pageAt(book.toc.rows.first().start))
        assertTrue(requireNotNull(book.sentencesOn(0)).isEmpty())
    }

    @Test fun generatedFigureLabelsKeepTheirTargetWithoutBorrowingTheNextParagraph() = runBlocking {
        val dir = temp.newFolder()
        val html = """<div class="figcenter"><span id="img_a"></span></div>
            <div class="figcenter"><span id="img_b"></span> <span class="caption">Sea.</span></div>
            <p>After.</p>"""
        File(dir, file.path).writeText(html)
        val store = SourceArtifacts(temp.newFolder(), "figures", input)
        val book = requireNotNull(store.complete(spine, dir, { true }) { _, _ -> layout(dir, html) })
        val source = requireNotNull(book.source(0))
        assertEquals(0, book.pageAt(SourcePoint(0, source.anchors.getValue("img_a"))))
        assertEquals(3, book.pageCount)
        assertTrue(requireNotNull(book.sentencesOn(0)).isEmpty())
        val caption = requireNotNull(book.sentencesOn(1))
        assertEquals(0, caption.first().sourceEnd - caption.first().sourceStart)
        assertEquals(source.logical.sentences.first().id, caption.first().sentenceId)
        assertNotEquals(caption.first().sentenceId, book.sentencesOn(2)?.first()?.sentenceId)
    }
}

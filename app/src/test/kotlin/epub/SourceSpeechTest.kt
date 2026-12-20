package io.github.fpqc.doxa.epub

import androidx.compose.ui.text.AnnotatedString
import io.github.fpqc.doxa.epubreader.BookSpeech
import io.github.fpqc.doxa.epubreader.BookUtterances
import io.github.fpqc.doxa.epubreader.SpeechMove
import io.github.fpqc.doxa.epubreader.SpeechRead
import io.github.fpqc.doxa.paginatedreader.NativeSpeechLine
import io.github.fpqc.doxa.paginatedreader.data.point
import io.github.fpqc.doxa.paginatedreader.data.locate
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.Page
import io.github.fpqc.doxa.paginatedreader.ParagraphBlock
import io.github.fpqc.doxa.paginatedreader.UserAgentStylesheet
import io.github.fpqc.doxa.paginatedreader.data.BookProcessingInput
import io.github.fpqc.doxa.paginatedreader.data.SourceArtifacts
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceSpeechTest {
    @get:Rule val temp = TemporaryFolder()

    private suspend fun indexed(cache: File, width: Int = 600, split: Boolean = true, first: String = "One long sentence."): io.github.fpqc.doxa.paginatedreader.data.IndexedBook {
        val dir = temp.newFolder()
        val files = listOf("a", "b", "c", "d").mapIndexed { i, path -> SourceDocument(i, path, path) }
        val spine = SourceSpine(files, listOf(
            EpubTocEntry("Opening", "a", null, 0), EpubTocEntry("Second", "a", "two", 1),
            EpubTocEntry("Final", "d", "end", 0)))
        File(dir, "a").writeText("""<p>$first</p><p id="two" class="wide">Wide only.</p>""")
        File(dir, "dot.png").writeBytes(java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="))
        for (path in listOf("b", "c")) File(dir, path).writeText("""<img src="dot.png">""")
        File(dir, "d").writeText("""<p>Across files.</p><p id="end"><q>End.</q></p>""")
        val input = BookProcessingInput(emptyList(), UserAgentStylesheet.default,
            mapOf("style" to "@media (max-width:400px) { p.wide { display:none } }"),
            16f, 1f, width, 800, styleConfigHash = if (split) width else width + 1,
            bookLanguage = "en", sourceSpine = spine)
        val store = SourceArtifacts(cache, "book", input)
        val addresses = requireNotNull(store.addresses(requireNotNull(store.prepare(spine, dir, 2) { true })))
        val book = requireNotNull(store.complete(spine, dir, { true }) { file, _ ->
            val view = requireNotNull(store.load(file.index, addresses[file.index])).visible
            view.blocks.flatMap { block ->
                val text = view.text.substring(block.start, block.end)
                fun page(value: String, start: Int) = Page(listOf(ParagraphBlock(
                    AnnotatedString(value), cfi = "/4/${block.index}", blockIndex = block.index, startCharOffsetInSource = start)))
                if (split && text.startsWith("One ")) listOf(page("One", 0), page(text.drop(4), 4))
                else listOf(page(text, 0))
            }.ifEmpty {
                val index = view.objects.keys.single()
                listOf(Page(listOf(io.github.fpqc.doxa.paginatedreader.ImageBlock("dot.png", null, blockIndex = index))))
            }
        })
        return book
    }

    private suspend fun open(cache: File, width: Int = 600, split: Boolean = true) =
        BookSpeech(indexed(cache, width, split))

    @Test fun legalCaseKeepsOneSpeechUnitAcrossPagesAndWarmReflow() = runBlocking {
        val cache = temp.newFolder()
        val first = "One case was Wade v. Jacobs. They appealed."
        for (split in listOf(true, false)) {
            val book = indexed(cache, split = split, first = first)
            val units = requireNotNull(BookUtterances.assemble(book) { true }).units
            // Short sentences share a synthesis request but retain distinct navigation IDs.
            assertEquals(first, units.first().text)
            val speech = BookSpeech(book)
            val opening = speech.onPage(0) { true } as SpeechRead.Sentence
            val next = speech.move(opening, SpeechMove.Next) { true } as SpeechRead.Sentence
            assertEquals("One case was Wade v. Jacobs.", opening.text.trim())
            assertEquals("They appealed.", next.text.trim())
            assertEquals(first.indexOf("They"), next.visibleStart)
            assertEquals(opening.id, (speech.move(next, SpeechMove.Previous) { true } as SpeechRead.Sentence).id)
        }
    }

    @Test fun decorativePauseDoesNotBecomeASpeechStopAfterReflow() = runBlocking {
        val cache = temp.newFolder()
        val first = "One step! ――! Why?"
        for (split in listOf(true, false)) {
            val book = indexed(cache, split = split, first = first)
            val speech = BookSpeech(book)
            val opening = speech.onPage(0) { true } as SpeechRead.Sentence
            val next = speech.move(opening, SpeechMove.Next) { true } as SpeechRead.Sentence
            assertEquals("One step! ――!", opening.text.trim())
            assertEquals("Why?", next.text.trim())
            assertEquals(first.indexOf("Why"), next.visibleStart)
            assertEquals(opening.id, (speech.move(next, SpeechMove.Previous) { true } as SpeechRead.Sentence).id)
            assertEquals(first, requireNotNull(BookUtterances.assemble(book) { true }).units.first().text)
        }
    }

    @Test fun markerInsideSentenceSplitsPlaybackWithoutChangingSentenceOrWords() = runBlocking {
        for (split in listOf(false, true)) {
            val book = indexed(temp.newFolder(), split = split, first = """One long <span id="two">sentence.</span>""")
            val units = requireNotNull(BookUtterances.assemble(book) { true }).units
            assertEquals(listOf("Opening", "Second"), units.take(2).map { it.sectionTitle })
            assertEquals(units[0].sentenceId, units[1].sentenceId)
            assertEquals("One long", units[0].text.trim())
            assertEquals("sentence.", units[1].text)
            assertEquals(9, units[1].visibleOffset)
        }
    }

    @Test fun sessionOrderAndUnitsIgnorePageBreaksAndSkipSilentFiles() = runBlocking {
        val book = indexed(temp.newFolder())
        val stream = requireNotNull(BookUtterances.assemble(book) { true })
        assertEquals(listOf(0, 0, 3, 3), stream.units.map { it.sourceIndex })
        assertEquals(listOf("Opening", "Second", "Second", "Final"), stream.units.map { it.sectionTitle })
        val flow = indexed(temp.newFolder(), split = false)
        assertEquals(stream.units, BookUtterances.assemble(flow) { true }!!.units)
        val suffix = BookSpeech(book).onPage(1) { true } as SpeechRead.Sentence
        val entered = requireNotNull(stream.atPage(suffix))
        for (index in listOf(0, 3)) {
            val local = BookUtterances.window(requireNotNull(book.source(index)), requireNotNull(book.pages(index)), book.toc)
            assertEquals(stream.units.filter { it.sourceIndex == index }.map { it.copy(masks = emptySet()) },
                local.units.map { it.copy(masks = emptySet()) })
            if (index == 0) {
                val same = requireNotNull(local.atVisible(index, suffix.id, suffix.visibleStart))
                assertEquals(entered.chunks[entered.index].text, same.chunks[same.index].text)
                assertEquals(entered.chunks[entered.index].authored, same.chunks[same.index].authored)
            }
        }
        assertEquals("long sentence.", entered.chunks[entered.index].text)
        val suffixRange = requireNotNull(entered.chunks[entered.index].authored)
        assertEquals(4, suffixRange.start)
        assertEquals(stream.units.first().authored?.end, suffixRange.end)
        val across = requireNotNull(stream.atPassage(3, "/4/0", 0, true))
        assertEquals("Across files.", across.chunks[across.index].text)
        assertEquals("Wide only.", across.chunks[across.index - 1].text)
        assertNull(BookUtterances.assemble(book) { false })
        val narrow = indexed(temp.newFolder(), width = 300)
        assertEquals(listOf(0, 3, 3), BookUtterances.assemble(narrow) { true }!!.units.map { it.sourceIndex })
    }

    @Test fun paragraphGroupingReusesTheSameIndexedSentencesAndHighlightRange() = runBlocking {
        val paragraph = "One " + "word ".repeat(34) + "ends. Another " + "word ".repeat(32) + "ends."
        val book = indexed(temp.newFolder(), split = true, first = paragraph)
        val standard = requireNotNull(BookUtterances.assemble(book) { true })
        val grouped = requireNotNull(BookUtterances.assemble(book, byParagraph = true) { true })
        val window = BookUtterances.window(requireNotNull(book.source(0)), requireNotNull(book.pages(0)),
            book.toc, byParagraph = true)
        val unit = grouped.units.first()
        assertTrue(standard.units.size > grouped.units.size)
        assertEquals(paragraph, unit.text)
        assertEquals(paragraph, unit.spokenText)
        assertEquals(0, unit.startOffsetInSource)
        assertEquals(paragraph.length, unit.authored?.end)
        assertEquals(standard.units.first().sentenceId, unit.sentenceId)
        assertEquals("Wide only.", grouped.units[1].text)
        assertEquals(grouped.units.filter { it.sourceIndex == 0 }, window.units)
        val second = standard.units[1]
        val start = requireNotNull(window.atVisible(0, requireNotNull(second.sentenceId), second.visibleOffset))
        assertEquals(second.text, start.chunks[start.index].text)
        assertEquals(second.startOffsetInSource, start.chunks[start.index].startOffsetInSource)
        assertEquals(standard.units, BookUtterances.assemble(book) { true }!!.units)
    }

    @Test fun groupingAndLongSplitsKeepAuthoredRanges() = runBlocking {
        val first = "First. Second."
        val grouped = indexed(temp.newFolder(), first = first)
        val merged = requireNotNull(BookUtterances.assemble(grouped) { true }).units.first()
        assertEquals(first, merged.text)
        assertEquals(first.length, merged.authored?.end)
        val long = "a".repeat(4500)
        val book = indexed(temp.newFolder(), first = long)
        val parts = requireNotNull(BookUtterances.assemble(book) { true }).units.take(3)
        val paragraphs = BookUtterances.assemble(book, byParagraph = true) { true }!!.units.take(2)
        assertEquals(listOf(4000, 500), paragraphs.map { it.spokenText.length })
        assertEquals(listOf(0, 4000), paragraphs.map { it.startOffsetInSource })
        assertEquals(listOf(4000, 4500), paragraphs.map { it.authored?.end })
        assertEquals(long, paragraphs.joinToString("") { it.text })
        assertEquals(long, parts.joinToString("") { it.text })
        assertEquals(1, parts.map { it.sentenceId }.distinct().size)
        assertEquals(listOf(0, 2000, 4000), parts.map { it.authored?.start })
        assertEquals(listOf(2000, 4000, 4500), parts.map { it.authored?.end })
    }

    @Test fun authoredPositionsStayStableWhenAParagraphDisappears() = runBlocking {
        val wide = indexed(temp.newFolder())
        val narrow = indexed(temp.newFolder(), width = 300)
        val source = requireNotNull(wide.source(0))
        val hidden = requireNotNull(source.point(Locator(0, 1, 2)))
        val reduced = requireNotNull(narrow.source(0))
        assertNull(reduced.locate(hidden))
        assertNotNull(reduced.locate(hidden, nearest = true))
        assertEquals(Locator(0, 1, 2), source.locate(hidden))
        assertEquals(wide.progress(hidden), narrow.progress(hidden))
        val tail = requireNotNull(wide.source(3))
        val inside = requireNotNull(tail.point(Locator(3, 1, 2)))
        assertEquals(Locator(3, 1, 2), narrow.source(3)!!.locate(inside))
        assertEquals(wide.progress(inside), narrow.progress(inside))
        assertTrue(requireNotNull(wide.progress(inside)) in 1f..99f)
        assertEquals(100f, wide.progress(inside, lastPage = true))
        assertEquals(0f, wide.progress(SourcePoint(0, 0)))
        assertNull(source.locate(inside))
        assertNull(source.point(Locator(0, 0, Int.MAX_VALUE)))
        assertNull(wide.progress(SourcePoint(0, Int.MAX_VALUE)))
        val plate = requireNotNull(wide.source(1))
        val image = Locator(1, plate.visible.objects.keys.single(), 0)
        assertEquals(image, plate.locate(requireNotNull(plate.point(image))))
    }

    @Test fun verticalEntryUsesWholeSentenceAndReturnRespectsTheVisibleSuffix() = runBlocking {
        val speech = open(temp.newFolder())
        val start = speech.onPage(0) { true } as SpeechRead.Sentence
        val suffix = speech.onPage(1) { true } as SpeechRead.Sentence
        val block = ParagraphBlock(AnnotatedString(start.text), blockIndex = 0, cfi = "/4")
        fun line(a: Int, b: Int) = NativeSpeechLine(0, block, a, b, 0f)
        val sliver = listOf(line(16, 17))
        assertEquals(start, speech.onLines(sliver) { true })
        assertEquals(true, speech.visible(suffix, sliver) { true })
        assertEquals(false, speech.visible(suffix, listOf(line(0, 3))) { true })
        assertEquals(SpeechRead.NoVisibleSpeech, speech.onLines(listOf(line(3, 4))) { true })
        assertEquals(SpeechRead.NoVisibleSpeech, speech.onLines(emptyList()) { true })
        assertEquals(SpeechRead.Superseded, speech.onLines(sliver) { false })
        var checks = 0
        assertEquals(SpeechRead.Superseded, speech.onLines(sliver) { ++checks == 1 })
        val stale = listOf(sliver.single().copy(block = block.copy(content = AnnotatedString("X".repeat(18)))))
        assertEquals(SpeechRead.Unavailable, speech.onLines(stale) { true })
        assertNull(speech.visible(start, stale) { true })
        val continuation = NativeSpeechLine(0, block.copy(content = AnnotatedString(suffix.text),
            startCharOffsetInSource = 4), 0, 1, 0f)
        assertEquals(start, speech.onLines(listOf(continuation)) { true })
        assertFalse(continuation.intersects("/4", 0, 4))
        assertTrue(continuation.intersects("/4", 4, 1))
        assertFalse(continuation.intersects(null, 4, 1))
    }

    @Test fun previousAndNextCrossTwoSilentFilesInBothDirections() = runBlocking {
        val speech = open(temp.newFolder())
        val first = speech.onPage(0) { true } as SpeechRead.Sentence
        assertEquals("One long sentence.", first.text)
        assertEquals(SpeechRead.Boundary, speech.move(first, SpeechMove.Previous) { true })
        val wide = speech.move(first, SpeechMove.Next) { true } as SpeechRead.Sentence
        assertEquals("Second", wide.section?.title)
        val across = speech.move(wide, SpeechMove.Next) { true } as SpeechRead.Sentence
        assertEquals(5, across.firstPage)
        assertEquals("Across files.", across.text)
        assertEquals("Second", across.section?.title)
        for (page in 4 downTo 3) assertEquals(SpeechRead.Silent(page), speech.onPage(page) { true })
        assertEquals(wide, speech.move(across, SpeechMove.Previous) { true })
        val last = speech.move(across, SpeechMove.Next) { true } as SpeechRead.Sentence
        assertEquals("Final", last.section?.title)
        assertEquals("“End.”", last.text)
        assertEquals(SpeechRead.Boundary, speech.move(last, SpeechMove.Next) { true })
    }

    @Test fun reflowPreservesSuffixAndHiddenSpeechAdvancesExactlyOnce() = runBlocking {
        val cache = temp.newFolder()
        val wide = open(cache)
        val part = wide.onPage(1) { true } as SpeechRead.Sentence
        assertEquals("long sentence.", part.text)
        assertEquals((wide.onPage(0) { true } as SpeechRead.Sentence).id, part.id)
        val narrow = open(cache, 360, false)
        assertEquals(1, part.firstPage)
        assertEquals(part.copy(firstPage = 0), narrow.move(part, SpeechMove.Rebind) { true })
        assertEquals(SpeechRead.Superseded, narrow.move(part.copy(logicalKey = "obsolete"), SpeechMove.Next) { true })
        val hidden = wide.move(part, SpeechMove.Next) { true } as SpeechRead.Sentence
        val next = narrow.move(hidden, SpeechMove.Rebind) { true } as SpeechRead.Sentence
        assertEquals("Across files.", next.text)
        assertEquals(next.id, (wide.move(next, SpeechMove.Rebind) { true } as SpeechRead.Sentence).id)
        assertEquals("One long sentence.", (narrow.move(next, SpeechMove.Previous) { true } as SpeechRead.Sentence).text)
    }

    @Test fun interruptedRequestsAndMissingFilesCannotAdvance() = runBlocking {
        val cache = temp.newFolder()
        val speech = open(cache)
        var checks = 0
        assertEquals(SpeechRead.Superseded, speech.onPage(0) { ++checks == 1 })
        val wide = speech.onPage(2) { true } as SpeechRead.Sentence
        cache.walk().filter { it.name.startsWith("mask-") }.forEach { assertTrue(it.delete()) }
        assertEquals(SpeechRead.Unavailable, speech.move(wide, SpeechMove.Next) { true })
    }
}

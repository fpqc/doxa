package io.github.fpqc.doxa.epub

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import io.github.fpqc.doxa.epubreader.BookSpeech
import io.github.fpqc.doxa.epubreader.SpeechRead
import io.github.fpqc.doxa.epub.source.forEachBoundedLine
import io.github.fpqc.doxa.epub.source.publishHtmlSource
import io.github.fpqc.doxa.paginatedreader.*
import io.github.fpqc.doxa.paginatedreader.data.BookProcessingInput
import io.github.fpqc.doxa.paginatedreader.data.SourceArtifacts
import io.github.fpqc.doxa.paginatedreader.data.projectSourcePages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceNativeLayoutTest {
    @get:Rule val temp = TemporaryFolder()

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @Test fun livePagesAndVerticalLinesShareOriginalAnchorsAcrossWarmReopenAndMediaChanges() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val context = RuntimeEnvironment.getApplication() as Context
        val database = androidx.room.Room.inMemoryDatabaseBuilder(context,
            io.github.fpqc.doxa.paginatedreader.data.BookCacheDatabase::class.java).allowMainThreadQueries().build()
        try {
            kotlinx.coroutines.runBlocking {
                val fixture = SourceFixture(
                    bodies = listOf("""<p id="a">Start.</p><p class="x">Hidden.</p>
                        <p>Before <span id="b">target</span> after.</p>"""),
                    nav = listOf("s0.xhtml#a", "s0.xhtml#b"),
                    css = "@media (max-width: 400px) { p.x { display: none } }"
                )
                val book = EpubParser(context).createEpubBook(fixture.epub().inputStream(),
                    "live", extractionDirOverride = temp.newFolder())
                val density = Density(1f)
                val style = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, color = Color.Black)
                val resolver = createFontFamilyResolver(context)
                var expected: SourcePoint? = null
                for (width in listOf(400, 400, 600)) {
                    val reader = BookPaginator(this, book.chaptersForPagination,
                        TextMeasurer(resolver, density, LayoutDirection.Ltr), Constraints(maxWidth = width, maxHeight = 480),
                        style, book.extractionBasePath, density, emptyMap(), false, Color.White, Color.Black, "live", 0,
                        book.css, UserAgentStylesheet.default, database.bookCacheDao(),
                        kotlinx.serialization.protobuf.ProtoBuf { serializersModule = semanticBlockModule },
                        emptyList(), context, MathMLRenderer(context),
                        io.github.fpqc.doxa.shared.reader.ReaderTypographyLayer(), 1f, verticalMarginMultiplier = 1f,
                        sourceSpine = book.sourceSpine, bookLanguage = book.language)
                    try {
                        kotlinx.coroutines.withTimeout(30_000) {
                            while (reader.isLoading) kotlinx.coroutines.delay(10)
                        }
                        val index = requireNotNull(reader.prepareSourceBook())
                        assertEquals(index.pageCount, reader.totalPageCount)
                        val target = index.toc.rows.last().start
                        if (expected == null) expected = target
                        assertEquals(expected, target)
                        val page = requireNotNull(reader.cachedPage(requireNotNull(index.pageAt(target))))
                        val view = requireNotNull(index.rendered(0))
                        val vertical = requireNotNull(reader.getFlowBlocksForSpineItem(0))
                        for (content in listOf(page.content, vertical)) {
                            val blocks = flattenTextContentBlocksForNavigation(content)
                            assertEquals(width > 400, blocks.any { "Hidden" in it.content.text })
                            val part = blocks.single { "target" in it.content.text }
                            val at = part.content.text.indexOf("target")
                            val word = requireNotNull(view.ranges(part, at, at + 6)).single()
                            assertEquals(target, word.start)
                            val speech = BookSpeech(index)
                            val line = NativeSpeechLine(0, part, at, at + 1, 0f)
                            val spoken = speech.onLines(listOf(line)) { true } as SpeechRead.Sentence
                            assertEquals("Before target after.", spoken.text)
                            assertEquals(true, speech.visible(spoken, listOf(line)) { true })
                            assertEquals(listOf(at until at + 6), view.displayed(part, word))
                        }
                    } finally {
                        reader.dispose()
                    }
                }
            }
        } finally {
            database.close()
            Dispatchers.resetMain()
        }
    }

    @Test fun originalFileWithMultipleAnchorsKeepsAllPageAndSentenceBoundaries() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            runTest {
                val density = Density(1f)
                val style = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, color = Color.Black)
                val bounds = Constraints(maxWidth = 400, maxHeight = 480)
                val resolver = createFontFamilyResolver(RuntimeEnvironment.getApplication() as Context)
                fun provider() = SuspendingAndroidBlockMeasurementProvider(
                    TextMeasurer(resolver, density, LayoutDirection.Ltr), bounds, style, density, 1f
                )
                val file = SourceDocument(0, "a.xhtml", "Opening")
                val spine = SourceSpine(listOf(file), listOf(0, 300, 600).map {
                    EpubTocEntry("Section $it", file.path, "p$it", 0)
                })
                val directory = temp.newFolder()
                val html = buildString {
                    append("<html><body>")
                    repeat(720) {
                        append("<p id='p$it'>A boat marked <q>Number $it</q> entered the harbor. ")
                        append("The light on the pier was still visible from the river.</p>")
                    }
                    append("</body></html>")
                }
                File(directory, file.path).writeText(html)
                val input = BookProcessingInput(emptyList(), UserAgentStylesheet.default, emptyMap(),
                    16f, 1f, 400, 480, bookLanguage = "en", sourceSpine = spine)
                val store = SourceArtifacts(temp.newFolder(), "fixture", input)
                val key = requireNotNull(store.prepare(spine, directory, 1) { true })
                val indexed = requireNotNull(store.load(0, requireNotNull(store.addresses(key)).single()))
                val ua = CssParser.parse(UserAgentStylesheet.default, null, 16f, 1f, bounds, false)
                val blocks = androidHtmlToSemanticBlocks(html, ua.rules, style, file.path, directory.path,
                    density, emptyMap(), bounds, bookLanguage = "en", media = SourceMedia())
                val styler = SharedContentStyler(style, emptyMap(), density, false, Color.White, Color.Black,
                    applyThemeToSvg = { it }, embedImagesInSvg = { it })
                val importer = SingleFileImporter(RuntimeEnvironment.getApplication())
                val baseline = paginate(styler.style(blocks), bounds.maxHeight, provider(), density)
                assertTrue(baseline.size > 1)
                val reference = requireNotNull(projectSourcePages(indexed, baseline))
                for ((workers, budget) in listOf(1 to 1024, 2 to 4096, 4 to 16384)) {
                    val logical = indexSource(0, "en", indexed.logical.text, budget, workers)
                    assertEquals(indexed.logical.sentences, logical.sentences)
                    val dir = temp.newFolder()
                    val doc = html.reader().buffered().use { it.forEachBoundedLine(dir, budget) {} }
                    val saved = doc.publishHtmlSource(dir, "Book", null, importer::sanitizeDocument, 256000)
                    val stored = File(dir, saved.files.single().path).readText()
                    val parsed = androidHtmlToSemanticBlocks(stored, ua.rules, style, file.path, directory.path,
                        density, emptyMap(), bounds, bookLanguage = "en", media = SourceMedia(),
                        work = HtmlWork(budget, workers))
                    assertEquals(blocks, parsed)
                    val styled = styler.styleSource(parsed, budget, workers)
                    val pages = paginateSourceBlocks(styled, budget, bounds.maxHeight, provider(), density)
                    assertEquals(baseline, pages)
                    assertEquals(reference, projectSourcePages(indexed, pages))
                }
                val book = requireNotNull(store.complete(spine, directory, { true }) { _, _ -> baseline })
                val targets = book.toc.rows.map { requireNotNull(book.pageAt(it.start)) }
                assertEquals(3, targets.distinct().size)
                assertEquals(targets.sorted(), targets)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun unbrokenWordContinuesAcrossPagesAndParserBlocks() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            runTest {
                val density = Density(1f)
                val style = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, color = Color.Black)
                val bounds = Constraints(maxWidth = 400, maxHeight = 480)
                val resolver = createFontFamilyResolver(RuntimeEnvironment.getApplication() as Context)
                val file = SourceDocument(0, "word.xhtml", "Word")
                val spine = SourceSpine(listOf(file), emptyList())
                val directory = temp.newFolder()
                val word = "a".repeat(32_123)
                val html = "<html><body><p>$word</p></body></html>"
                File(directory, file.path).writeText(html)
                val input = BookProcessingInput(emptyList(), UserAgentStylesheet.default, emptyMap(),
                    16f, 1f, 400, 480, bookLanguage = "en", sourceSpine = spine)
                val store = SourceArtifacts(temp.newFolder(), "word", input)
                val key = requireNotNull(store.prepare(spine, directory, 2) { true })
                val indexed = requireNotNull(store.load(0, requireNotNull(store.addresses(key)).single()))
                val sentence = indexed.logical.sentences.single()
                val ua = CssParser.parse(UserAgentStylesheet.default, null, 16f, 1f, bounds, false)
                val blocks = androidHtmlToSemanticBlocks(html, ua.rules, style, file.path, directory.path,
                    density, emptyMap(), bounds, bookLanguage = "en", media = SourceMedia())
                assertEquals(listOf(32000, 123), blocks.filterIsInstance<SemanticTextBlock>().map { it.text.length })
                val styler = SharedContentStyler(style, emptyMap(), density, false, Color.White, Color.Black,
                    applyThemeToSvg = { it }, embedImagesInSvg = { it })
                val provider = SuspendingAndroidBlockMeasurementProvider(
                    TextMeasurer(resolver, density, LayoutDirection.Ltr), bounds, style, density, 1f)
                val pages = paginateSourceBlocks(styler.styleSource(blocks, 4096, 2),
                    4096, bounds.maxHeight, provider, density)
                assertTrue("must split inside a block", pages.size > blocks.size)
                val map = requireNotNull(projectSourcePages(indexed, pages))
                var offset = 0
                for ((i, page) in pages.withIndex()) {
                    val part = flattenTextContentBlocksForNavigation(page.content).joinToString("") { it.content.text }
                    assertTrue(part.isNotEmpty())
                    assertEquals(word.substring(offset, offset + part.length), part)
                    val end = offset + part.length
                    for (span in map.pages[i]) {
                        assertEquals(sentence.id, span.sentenceId)
                        assertEquals(offset, span.sourceStart)
                        offset = span.sourceEnd
                    }
                    assertEquals(end, offset)
                }
                assertEquals(word.length, offset)
                val book = requireNotNull(store.complete(spine, directory, { true }) { _, _ -> pages })
                val rendering = requireNotNull(book.rendered(0))
                var position = 0
                for (page in pages) for (fragment in flattenTextContentBlocksForNavigation(page.content)) {
                    val length = fragment.content.length
                    val line = requireNotNull(rendering.ranges(fragment, length - 1, length)).single()
                    assertEquals(position + length - 1, line.start.offset)
                    assertEquals(listOf(length - 1 until length), rendering.displayed(fragment, line))
                    position += length
                }
                assertEquals(word.length, position)
                val speech = BookSpeech(book)
                val first = speech.onPage(0) { true } as SpeechRead.Sentence
                assertEquals(word, first.text)
                val last = speech.onPage(pages.lastIndex) { true } as SpeechRead.Sentence
                assertEquals(first.id, last.id)
                assertEquals(word.substring(last.anchor.offset), last.text)
                assertEquals(pages.lastIndex, last.firstPage)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}

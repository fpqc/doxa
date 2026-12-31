package io.github.fpqc.doxa.epub

import io.github.fpqc.doxa.paginatedreader.maskSpeechNotes
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import io.github.fpqc.doxa.paginatedreader.CssParser
import io.github.fpqc.doxa.paginatedreader.SemanticTextBlock
import io.github.fpqc.doxa.paginatedreader.SourceMedia
import io.github.fpqc.doxa.paginatedreader.UserAgentStylesheet
import io.github.fpqc.doxa.paginatedreader.androidHtmlToSemanticBlocks
import io.github.fpqc.doxa.paginatedreader.data.IndexedBook
import io.github.fpqc.doxa.paginatedreader.ParagraphBlock
import io.github.fpqc.doxa.paginatedreader.Page
import io.github.fpqc.doxa.paginatedreader.data.SerializableEpubChapter
import io.github.fpqc.doxa.paginatedreader.data.BookProcessingInput
import io.github.fpqc.doxa.paginatedreader.data.SourceArtifacts
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferencesJson
import io.github.fpqc.doxa.shared.ReaderWordReplacementRule
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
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
class SourceArtifactsTest {
    @get:Rule val temp = TemporaryFolder()
    private val spine = SourceSpine(
        listOf(SourceDocument(0,"a","A"), SourceDocument(1,"b","B"), SourceDocument(2,"a","A")),
        listOf(EpubTocEntry("Middle","a","here",0))
    )
    private val input = BookProcessingInput(
        emptyList(), "", mapOf("book.css" to "@media (max-width:400px) { p.x { display:none } }"),
        16f, 1f, 401, 800, bookLanguage = "en", sourceSpine = spine
    )

    @Test fun speechMarkersSurviveCacheWithoutChangingTheBook() = runBlocking {
        val store = SourceArtifacts(temp.newFolder(), "notes", input)
        val html = """<p>19<sup>th</sup> x<sup>2</sup> 100 km.<sup>2</sup> E=mc<sup>2</sup>
            10<sup>−3</sup> H<sub>2</sub>O. Note.<sup>23</sup> Next
            <a href="#fn"><sup>4</sup></a> End<span role="doc-noteref">[5]</span>
            Last.<span style="vertical-align: super">6</span> Done.</p>"""
        val source = store.open(spine.files.first(), html, fixture())
        for (view in listOf(source.visible, requireNotNull(store.load(0, source.address)).visible)) {
            assertTrue(view.text.contains("Note.23"))
            val speech = view.text.maskSpeechNotes(view.speechOmissions)
            assertEquals(view.text.replace("23", "  ").replace("4", " ").replace("[5]", "   ")
                .replace("6", " "), speech)
            assertEquals(view.text.indexOf("Done"), speech.indexOf("Done"))
            assertSame(view.text, view.text.maskSpeechNotes(emptyList()))
        }
    }

    private fun fixture(): File = temp.newFolder().apply {
        File(this, "a").writeText("""<p>First.</p><p class="x">Hidden.</p><p>At <span id="here">target</span>.</p>""")
        File(this, "b").writeText("<p>Second.</p>")
    }

    @Test fun fb2SectionsKeepTheirGeneratedFilesInSourceOrder() = runBlocking {
        val xml = """<FictionBook><body><section><title><p>Start</p></title><p>Alpha</p></section>
            <section><title><p>End</p></title><p>Bravo</p></section></body></FictionBook>"""
        val book = Fb2Parser(org.robolectric.RuntimeEnvironment.getApplication()).createFb2Book(
            xml.byteInputStream(), "sections", "sections.fb2", extractionDirOverride = temp.newFolder())
        val original = requireNotNull(book.sourceSpine)
        assertEquals(listOf(0, 1), original.files.map { it.index })
        val store = SourceArtifacts(temp.newFolder(), "sections", input.copy(sourceSpine = original))
        val key = requireNotNull(store.prepare(original, File(book.extractionBasePath), 2) { true })
        val addresses = requireNotNull(store.addresses(key))
        listOf("Alpha", "Bravo").forEachIndexed { index, word ->
            assertTrue(requireNotNull(store.load(index, addresses[index])).logical.text.contains(word))
        }
    }

    @Test fun generatedFilesNeedNoInlineHtmlAndUnlistedFilesRemainReadable() {
        val files = listOf(
            EpubChapter("zero", "intro.html", "Preface", "intro.html", "", "", isInToc = false),
            EpubChapter("one", "body.html", "Body", "body.html", "", "<p>Body</p>")
        )
        val spine = requireNotNull(files.structuralSpine())
        assertEquals(listOf("intro.html", "body.html"), spine.files.map { it.path })
        assertEquals("body.html", spine.navigation.single().absolutePath)
        assertEquals(spine, files.map { it.copy(htmlContent = "") }.structuralSpine())
        assertNull(emptyList<EpubChapter>().structuralSpine())
    }

    @Test fun mobiPageBreaksRetainOnlyFilesActuallyWritten() {
        val directory = temp.newFolder()
        val files = buildMobiChaptersWithoutToc(
            "<p>one</p><mbp:pagebreak/><mbp:pagebreak/><p>two</p>", directory, emptyMap(), emptyMap())
        val spine = requireNotNull(files.structuralSpine())
        assertEquals(listOf("Chapter 1", "Chapter 3"), spine.navigation.map { it.label })
        assertEquals(listOf(0, 1), spine.files.map { it.index })
        assertTrue(spine.files.all { File(directory, it.contentPath).isFile })
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test fun originalInputRoundTripsThroughWorkerProtocol() {
        val restored = ProtoBuf.decodeFromByteArray<BookProcessingInput>(ProtoBuf.encodeToByteArray(input))
        assertEquals(spine, restored.sourceSpine)
        assertTrue(restored.chapters.isEmpty())
    }

    @Test fun openingUsesTheVerifiedProjectionOnColdWarmAndDamagedCacheReads() = runBlocking {
        val root = fixture()
        val cache = temp.newFolder()
        val store = SourceArtifacts(cache, "open", input)
        val doc = spine.files.first()
        val html = File(root, doc.path).readText()
        val cold = store.open(doc, html, root)
        val disk = requireNotNull(store.load(0, cold.address))
        assertEquals(disk.visible.text, cold.visible.text)
        assertEquals(disk.logical.sentences, store.open(doc, html, root).logical.sentences)
        cache.walk().single { it.name.startsWith("mask-") }.writeText("broken")
        assertEquals(cold.visible.runs, store.open(doc, html, root).visible.runs)
        assertNotNull(store.load(0, cold.address))
        assertNotEquals(cold.address, store.open(doc, html + "<p>Extra.</p>", root).address)
    }

    @Test fun progressAndTocDoNotBuildMasksOrEvictTheVisibleSource() = runBlocking {
        val root = fixture()
        val cache = temp.newFolder()
        val layout = io.github.fpqc.doxa.paginatedreader.data.LayoutSources(cache, "lengths", input, root)
        val recent = requireNotNull(layout.source(1))
        val first = requireNotNull(layout.toc().target("a", "here"))
        assertTrue(first.start.offset > 0)
        val progress = requireNotNull(layout.progress(SourcePoint(1, 0), false))
        assertTrue(progress in 1f..49.99f)
        assertSame(recent, layout.source(1))
        assertEquals(1, cache.walk().count { it.name.startsWith("mask-") })
        val narrow = io.github.fpqc.doxa.paginatedreader.data.LayoutSources(
            cache, "lengths", input.copy(constraintsMaxWidth = 400), root)
        assertEquals(progress, narrow.progress(SourcePoint(1, 0), false))
        assertEquals(first, narrow.toc().target("a", "here"))
        assertEquals(1, cache.walk().count { it.name.startsWith("mask-") })
    }

    @Test fun changingLayoutReusesTextAndKeysVisibilityByOutcomes() = runBlocking {
        val directory = fixture()
        val cache = temp.newFolder()
        suspend fun load(spec: BookProcessingInput, workers: Int) = SourceArtifacts(cache, "book", spec).let { store ->
            val key = requireNotNull(store.prepare(spine, directory, workers) { true })
            requireNotNull(store.addresses(key)).mapIndexed { index, address ->
                requireNotNull(store.load(index, address))
            }
        }
        val wide = load(input, 1)
        assertEquals(listOf(0,1,2), wide.map { it.logical.sourceIndex })
        assertNotEquals(wide[0].logical.sentences.first().id, wide[2].logical.sentences.first().id)
        val reader = SourceArtifacts(cache, "book", input)
        val reflowCounts = SourceArtifacts(cache, "book", input.copy(baseFontSizeSp = 25f))
        assertEquals(wide.map { it.logical.sentences.size }, reflowCounts.sentenceCounts(spine)?.toList())
        assertNull(SourceArtifacts(cache, "book", input.copy(bookLanguage = "fr")).sentenceCounts(spine))
        assertNull(reader.load(2, wide[0].address))
        assertNull(reader.load(0, wide[0].address.copy(visible = wide[1].address.visible)))
        val files = cache.walk().filter { it.name.startsWith("text-") }.toList()
        assertEquals(3, files.size)
        files.forEach { assertTrue(it.setLastModified(10000)) }
        val reflow = load(input.copy(baseFontSizeSp = 24f, constraintsMaxWidth = 810), 3)
        assertEquals(wide.map { it.address }, reflow.map { it.address })
        val narrow = load(input.copy(constraintsMaxWidth = 400), 2)
        assertTrue(files.all { it.lastModified() == 10000L })
        val a = wide.first()
        val b = narrow.first()
        assertEquals(a.logical.sentences, b.logical.sentences)
        assertEquals(a.logical.text, b.logical.text)
        assertEquals(a.address.logical, b.address.logical)
        assertNotEquals(a.address.visible, b.address.visible)
        assertTrue("Hidden" in a.visible.text)
        assertFalse("Hidden" in b.visible.text)
        for (item in listOf(a,b)) {
            val start = item.anchors.getValue("here")
            val match = item.visible.runs.firstNotNullOf { it.displayed(start, start + 6) }
            assertEquals("target", item.visible.text.substring(match))
        }
        val rules = ReaderBookReplacementPreferences().withFileRules(
            "book", listOf(ReaderWordReplacementRule("r", "First", "Changed"))
        )
        val edited = load(input.copy(bookReplacementFileId = "book",
            bookReplacementPreferencesJson = ReaderBookReplacementPreferencesJson.encode(rules)), 1).first()
        assertNotEquals(a.address.logical, edited.address.logical)
        assertTrue("Changed" in edited.logical.text)
        assertNotEquals(a.address.logical, load(input.copy(bookLanguage = "fr"), 1).first().address.logical)
    }

    @Test fun pageBindingsFollowSentenceIdsAcrossSplitsAndEmptyPages() = runBlocking {
        val directory = fixture()
        File(directory, "a").writeText("<p>One sentence. Another sentence.</p>")
        val source = SourceSpine(spine.files.take(1), emptyList())
        val spec = input.copy(sourceSpine = source, styleConfigHash = 7,
            chapters = listOf(SerializableEpubChapter("", "Opening", "synthetic"),
                SerializableEpubChapter("", "Actual", "a")))
        val cache = temp.newFolder()
        val store = SourceArtifacts(cache, "book", spec)
        val key = requireNotNull(store.prepare(source, directory, 1) { true })
        val address = requireNotNull(store.addresses(key)).single()
        val indexed = requireNotNull(store.load(0, address))
        val block = indexed.visible.blocks.single()
        fun page(text: String, offset: Int) = Page(listOf(ParagraphBlock(
            AnnotatedString(text), blockIndex = block.index, startCharOffsetInSource = offset
        )))
        val pages = listOf(page("One ", 0), Page(emptyList()), page("sentence. Another sentence.", 4))
        assertNull(store.pageMap(0, address, listOf(page("Wrong.", 0))))
        assertNull(store.pageMap(0, address, pages.take(1)))
        assertNull(store.cachedPages(address))
        val calls = mutableListOf<Int>()
        store.prepare(source, directory, 1, measured = { index, _ -> calls += index; pages }) { true }
        assertEquals(listOf(1), calls)
        val ids = indexed.logical.sentences.map { it.id }
        val mapped = requireNotNull(store.cachedPages(address))
        assertEquals(listOf(ids.first()), mapped.pages.first().map { it.sentenceId }.distinct())
        assertTrue(mapped.pages[1].isEmpty())
        assertEquals(ids, mapped.pages.last().map { it.sentenceId }.distinct())
        assertEquals(4, mapped.pages.last().first().sourceStart)
        assertEquals(ids.first(), mapped.pages.last().first().chunkId)
        assertFalse(cache.walk().single { it.name.startsWith("pages-") }.readText().contains("chunkId"))
        val other = SourceArtifacts(cache, "book", spec.copy(styleConfigHash = 8))
        assertNull(other.cachedPages(address))
        val whole = requireNotNull(other.pageMap(0, address, listOf(page(indexed.visible.text, 0))))
        assertEquals(ids, whole.pages.single().map { it.sentenceId }.distinct())
        assertEquals(mapped, store.cachedPages(address))
    }

    @Test fun syntheticFragmentsNeverSupplyOriginalPageIndices() = runBlocking {
        val spec = input.copy(chapters = listOf(SerializableEpubChapter("", "Opening", "a", ".episteme-section-1")))
        val store = SourceArtifacts(temp.newFolder(), "book", spec)
        val key = store.prepare(spine, fixture(), 2, measured = { _, _ -> error("section reused") }) { true }
        assertNotNull(key)
    }

    @Test fun generatedMarksKeepTheirSentenceWithoutMovingSourceOffsets() = runBlocking {
        val dir = fixture()
        File(dir, "a").writeText("<p><q>Five.</q></p>")
        val original = SourceSpine(spine.files.take(1), emptyList())
        val store = SourceArtifacts(temp.newFolder(), "quotes", input.copy(sourceSpine = original))
        val key = requireNotNull(store.prepare(original, dir, 1) { true })
        val address = requireNotNull(store.addresses(key)).single()
        val source = requireNotNull(store.load(0, address))
        val block = source.visible.blocks.single()
        val text = source.visible.text
        assertEquals(7, text.length)
        val page = Page(listOf(ParagraphBlock(AnnotatedString(text), blockIndex = block.index)))
        val spans = requireNotNull(store.pageMap(0, address, listOf(page))).pages.single()
        assertEquals(0, spans.first().visibleStart)
        assertEquals(text.length, spans.last().visibleEnd)
        assertEquals(5, spans.last().sourceEnd)
        assertTrue(spans.all { it.sentenceId == source.logical.sentences.single().id })
    }

    @Test fun completeRequiresAllOriginalFilesAndReusesTheWorkerIndex() = runBlocking {
        val dir = fixture()
        val cache = temp.newFolder()
        val store = SourceArtifacts(cache, "book", input)
        val key = requireNotNull(store.prepare(spine, dir, 3) { true })
        val addresses = requireNotNull(store.addresses(key))
        val raw = addresses.mapIndexed { i, address -> requireNotNull(store.load(i, address)) }
        val calls = mutableListOf<Int>()
        fun pages(index: Int): List<Page> {
            val view = raw[index].visible
            return view.blocks.map { block ->
                Page(listOf(ParagraphBlock(AnnotatedString(view.text.substring(block.start, block.end)),
                    blockIndex = block.index, startCharOffsetInSource = block.origin)))
            }
        }
        store.pageMap(1, addresses[1], pages(1))
        val book = requireNotNull(store.complete(spine, dir, { true }) { file, html ->
            assertEquals(File(dir, file.contentPath).readText(), html)
            calls += file.index
            pages(file.index)
        })
        assertEquals(listOf(0, 2), calls)
        val parallel = requireNotNull(store.complete(spine, dir, { true }, verifyLayout = true, workers = 3) { file, _ ->
            if (file.index == 0) kotlinx.coroutines.delay(20)
            pages(file.index)
        })
        assertEquals(book.pageCount, parallel.pageCount)
        for (page in 0 until book.pageCount) assertEquals(book.sourceAt(page), parallel.sourceAt(page))
        assertEquals(3, book.sourceCount)
        assertEquals(7, book.pageCount)
        assertEquals(listOf(0,0,0,1,2,2,2), (0..6).map { book.sourceAt(it) })
        assertNull(book.sourceAt(-1))
        assertNull(book.sourceAt(7))
        val target = book.toc.rows.single().start
        assertEquals(0, target.sourceIndex)
        assertEquals(2, book.pageAt(target))
        assertEquals(6, book.pageAt(target.copy(sourceIndex = 2)))
        assertNotEquals(book.sentencesOn(0)?.first()?.sentenceId, book.sentencesOn(4)?.first()?.sentenceId)
        val warm = requireNotNull(store.complete(spine, dir, { true }) { _, _ -> error("warm layout") })
        assertEquals(book.toc.rows, warm.toc.rows)
        val total = raw.sumOf { it.logical.text.length }
        for (index in raw.indices) {
            assertEquals(book.firstPage(index), warm.firstPage(index))
            val point = SourcePoint(index, 0)
            val expected = raw.take(index).sumOf { it.logical.text.length } * 100f / total
            assertEquals(expected, requireNotNull(warm.progress(point)), .00001f)
            assertEquals(book.progress(point), warm.progress(point))
        }
        val next = SourceArtifacts(cache, "book", input.copy(styleConfigHash = 11))
        assertNull(next.complete(spine, dir, { true }) { _, _ -> emptyList() })
        var valid = true
        assertNull(next.complete(spine, dir, { valid }) { file, _ ->
            valid = false
            pages(file.index)
        })
        assertNull(next.cachedPages(addresses[0]))
    }

    @Test fun originalAndroidParserAndLogicalMapAgreeAcrossInlineBreakpoints() = runBlocking {
        val dir = fixture()
        File(dir, "a").writeText("""
            <html><head><style>
            @media (orientation: portrait) and (max-height: 600px) { .conditional { display: none } }
            @media (prefers-color-scheme: dark) { .light { display: none } }
            </style></head><body>
            <p>Start.</p><p class="conditional">Extra.</p>
            <p><span class="light">Light </span><q id="here">target</q>.</p></body></html>
        """.trimIndent())
        val original = SourceSpine(spine.files.take(1), spine.navigation)
        val cache = temp.newFolder()
        suspend fun open(height: Int, dark: Boolean): IndexedBook {
            val spec = input.copy(bookCss = emptyMap(), sourceSpine = original,
                constraintsMaxHeight = height, dark = dark, styleConfigHash = height)
            val store = SourceArtifacts(cache, "responsive", spec)
            return requireNotNull(store.complete(original, dir, { true }) { file, html ->
                val bounds = Constraints(maxWidth = spec.constraintsMaxWidth, maxHeight = height)
                val media = SourceMedia()
                val ua = CssParser.parse(UserAgentStylesheet.default, null, 16f, 1f, bounds, dark, media = media)
                androidHtmlToSemanticBlocks(html, ua.rules, TextStyle(fontSize = 16.sp),
                    file.path, dir.path, Density(1f), emptyMap(), bounds, media = media, dark = dark)
                    .filterIsInstance<SemanticTextBlock>().map {
                        Page(listOf(ParagraphBlock(AnnotatedString(it.text), blockIndex = it.blockIndex,
                            startCharOffsetInSource = it.startCharOffsetInSource)))
                    }
            })
        }
        val day = open(601, false)
        val night = open(600, true)
        val target = day.toc.rows.single().start
        assertEquals(target, night.toc.rows.single().start)
        assertEquals(2, day.pageAt(target))
        assertEquals(1, night.pageAt(target))
        assertEquals(day.source(0)?.logical?.sentences, night.source(0)?.logical?.sentences)
        assertTrue("Light" in requireNotNull(day.source(0)).visible.text)
        assertFalse("Light" in requireNotNull(night.source(0)).visible.text)
    }

    @Test fun staleGenerationDoesNotPublishBookManifest() = runBlocking {
        val cache = temp.newFolder()
        val store = SourceArtifacts(cache, "book", input)
        var checks = 0
        assertNull(store.prepare(spine, fixture(), 3) { ++checks == 1 })
        assertFalse(cache.walk().any { it.name.startsWith("book-") })
    }
}

package com.aryan.reader.epubreader

import androidx.compose.ui.text.buildAnnotatedString
import com.aryan.reader.paginatedreader.BookPaginator
import com.aryan.reader.paginatedreader.Locator
import io.mockk.coEvery
import com.aryan.reader.shared.READER_SEARCH_BLOCK_BOUNDARY_TAGS
import com.aryan.reader.shared.READER_SEARCH_SKIPPED_TAGS
import com.aryan.reader.shared.SearchResult
import com.aryan.reader.epub.EpubBook
import com.aryan.reader.epub.EpubChapter
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.jsoup.Jsoup
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class EpubReaderSearchTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `search scans existing chapter files case-insensitively and skips missing chapters`() = runTest {
        val root = temp.newFolder("book")
        writeChapter(root, "chapter1.xhtml", "<html><body><p>Alpha needle.</p></body></html>")
        writeChapter(root, "chapter2.xhtml", "<html><body><p>Needle one.</p><p>needle two.</p></body></html>")
        val book = epubBook(
            root = root,
            chapters = listOf(
                chapter("ch1", "One", "chapter1.xhtml"),
                chapter("missing", "Missing", "missing.xhtml"),
                chapter("ch2", "Two", "chapter2.xhtml")
            )
        )

        val results = createEpubSearcher(book)("NEEDLE")

        assertEquals(listOf("One", "Two", "Two"), results.map { it.locationTitle })
        assertEquals(listOf(0, 2, 2), results.map { it.locationInSource })
        assertEquals(listOf(0, 0, 1), results.map { it.occurrenceIndexInLocation })
        assertTrue(results.all { it.query == "NEEDLE" })
    }

    @Test
    fun `search records the chunk index the reader renders`() = runTest {
        val root = temp.newFolder("chunked")
        val paragraphs = (1..25).joinToString("") { index ->
            if (index == 22) "<p>late target appears here</p>" else "<p>filler $index</p>"
        }
        writeChapter(root, "chapter.xhtml", "<html><body>$paragraphs</body></html>")
        val book = epubBook(root, listOf(chapter("ch1", "Chunky", "chapter.xhtml")))

        val result = createEpubSearcher(book)("target").single()

        assertEquals(1, result.chunkIndex)
        assertEquals(0, result.occurrenceIndexInLocation)
        assertEquals("Chunky", result.locationTitle)
    }

    @Test
    fun `search chunk index follows the reader into a wrapped chapter`() = runTest {
        val root = temp.newFolder("wrapped")
        val paragraphs = (1..25).joinToString("") { index ->
            if (index == 22) "<p>late target appears here</p>" else "<p>filler $index</p>"
        }
        // Standard Ebooks layout: the whole chapter is one passthrough container.
        writeChapter(root, "chapter.xhtml", "<html><body><div class=\"chapter\">$paragraphs</div></body></html>")
        val book = epubBook(root, listOf(chapter("ch1", "Wrapped", "chapter.xhtml")))

        val result = createEpubSearcher(book)("target").single()

        // The reader descends into the lone wrapper and renders several chunks, so
        // "chunk 0 for every hit" was a lie that paged wrapped chapters to their
        // first match.
        val renderedChunks = splitBodyNodesIntoReaderChunks(
            Jsoup.parse(java.io.File(root, "chapter.xhtml"), "UTF-8").body().childNodes().toList()
        )
        assertTrue(renderedChunks.size > 1)
        assertEquals(1, result.chunkIndex)
        assertTrue(renderedChunks[result.chunkIndex].html.contains("late target appears here"))
    }

    @Test
    fun `footnote superscripts do not shift the ordinals of later hits`() = runTest {
        val root = temp.newFolder("footnotes")
        writeChapter(
            root,
            "chapter.xhtml",
            """
            <html><body>
              <p>Alpha needle beta<a epub:type="noteref" href="#n1"><sup>1</sup></a> gamma.</p>
              <p>Delta needle epsilon.</p>
              <aside epub:type="footnote" id="n1"><p>1. A note that mentions needle once.</p></aside>
            </body></html>
            """.trimIndent()
        )
        val book = epubBook(root, listOf(chapter("ch1", "Notes", "chapter.xhtml")))

        val results = createEpubSearcher(book)("needle")

        // Note text is chapter text and stays searchable; what matters is that
        // the superscript marker cannot move the ordinals the locator follows.
        assertEquals(listOf(0, 1, 2), results.map { it.occurrenceIndexInLocation })
        assertTrue(results.all { it.matchQuote.isNotBlank() })
        assertTrue(results.map { it.matchQuote }.any { it.contains("Delta needle epsilon") })
        assertTrue(results.map { it.matchQuote }.any { it.contains("mentions needle") })
    }

    @Test
    fun `webview search matcher mirrors the shared text contract`() {
        val script = java.io.File("src/main/assets/epub_reader.js").readText()
        fun objectKeys(marker: String): Set<String> {
            val body = script.substringAfter(marker).substringBefore("};")
            return Regex("(\\w+)\\s*:\\s*1").findAll(body).map { it.groupValues[1] }.toSet()
        }

        // Both sides must flatten chapters identically or hit ordinals drift.
        assertEquals(
            READER_SEARCH_BLOCK_BOUNDARY_TAGS,
            objectKeys("var READER_SEARCH_BLOCK_BOUNDARY_TAGS = {"),
        )
        assertEquals(
            READER_SEARCH_SKIPPED_TAGS,
            objectKeys("var READER_SEARCH_SKIPPED_TAGS = {"),
        )
    }

    @Test
    fun `search scans oversized text nodes in bounded windows`() = runTest {
        val root = temp.newFolder("bounded-window")
        val filler = "alpha ".repeat(7_000)
        writeChapter(
            root,
            "chapter.xhtml",
            "<html><body><p>${filler}Needle ${filler}pineedle ${filler}Needle</p></body></html>"
        )
        val book = epubBook(root, listOf(chapter("ch1", "Large", "chapter.xhtml")))

        val results = createEpubSearcher(book)("needle")

        assertEquals(2, results.size)
        assertEquals(listOf(0, 1), results.map { it.occurrenceIndexInLocation })
        assertTrue(results.all { it.snippet.text.contains("Needle", ignoreCase = true) })
    }

    @Test
    fun `search currently requires only a word start and highlights the matched substring`() = runTest {
        val root = temp.newFolder("word-start")
        writeChapter(root, "chapter.xhtml", "<html><body><p>cart art artist</p></body></html>")
        val book = epubBook(root, listOf(chapter("ch1", "Words", "chapter.xhtml")))

        val results = createEpubSearcher(book)("art")

        assertEquals(2, results.size)
        assertEquals(listOf("art", "art"), results.map { result ->
            val style = result.snippet.spanStyles.single()
            result.snippet.substring(style.start, style.end)
        })
    }

    @Test
    fun `vertical navigation changes chapter when needed and scrolls in place when chunk is loaded`() = runTest {
        val hit = searchResult(chapter = 1, chunk = 2, occurrence = 3)
        val session = EpubSearchSession(this) { listOf(hit) }
        val changes = mutableListOf<Pair<Int, Int>>()
        session.previewWeb(hit, 0) { chapter, chunk -> changes.add(chapter to chunk) }
        assertEquals(listOf(1 to 2), changes)
        session.previewWeb(hit, 1) { _, _ -> error("No reload") }
        val scripts = mutableListOf<String>()
        session.takeWebJump(session.webJump!!, 1, true)!!.dispatch(listOf(hit), emptyList(), 3) { scripts.add(it) }
        assertTrue(scripts.single().contains("scrollToChunkOccurrence(2, 0)"))
    }

    @Test
    fun `vertical navigation reloads same chapter when target chunk has not been loaded`() = runTest {
        val hit = searchResult(chapter = 0, chunk = 5, occurrence = 0)
        val session = EpubSearchSession(this) { listOf(hit) }
        session.previewWeb(hit, 0) { _, _ -> error("Reload only the missing chunk") }
        val scripts = mutableListOf<String>()
        session.takeWebJump(session.webJump!!, 0, true)!!.dispatch(listOf(hit), List(6) { "chunk $it" }, 5) {
            scripts.add(it)
        }
        assertEquals(2, scripts.size)
        assertTrue(scripts.first().contains("appendChunk(5, 'chunk 5')"))
        assertTrue(scripts.last().contains("scrollToChunkOccurrence(5, 0)"))
    }

    @Test
    fun webMotionRequiresEnabledSameChapterPreview() = runTest {
        val hit = searchResult(chapter = 1, chunk = 2, occurrence = 3)
        val session = EpubSearchSession(this) { listOf(hit) }
        fun script(chapter: Int, animate: Boolean): String {
            session.previewWeb(hit, chapter, animate) { _, _ -> }
            val scripts = mutableListOf<String>()
            session.takeWebJump(session.webJump!!, 1, true)!!.dispatch(listOf(hit), emptyList(), 3) { scripts.add(it) }
            return scripts.single()
        }
        assertTrue(script(1, true).contains("scrollToChunkOccurrence(2, 0, '', true)"))
        assertEquals(script(1, false), script(0, true))
    }

    @Test
    fun webJumpWaitsForOwnerAndRejectsSupersededOrClosedRequests() = runTest {
        val hit = searchResult(chapter = 1, chunk = 2, occurrence = 3)
        val session = EpubSearchSession(this) { listOf(hit) }
        session.queueWebJump(hit)
        val old = session.webJump!!
        session.queueWebJump(hit)
        val latest = session.webJump!!
        assertEquals(null, session.takeWebJump(old, 1, true))
        assertEquals(null, session.takeWebJump(latest, 0, true))
        assertEquals(null, session.takeWebJump(latest, 1, false))
        assertEquals(latest, session.takeWebJump(latest, 1, true))
        assertEquals(null, session.takeWebJump(latest, 1, true))
        session.queueWebJump(hit)
        val closing = session.webJump!!
        session.close()
        assertEquals(null, session.takeWebJump(closing, 1, true))
    }

    @Test
    fun verticalDoneWaitsForMatchingLandingAndDragRejectsLateCompletion() = runTest {
        val hit = searchResult(chapter = 0, chunk = 0, occurrence = 0)
        val session = EpubSearchSession(this) { listOf(hit) }
        val paginator = mockk<BookPaginator>()
        val locator = Locator(0, 1, 4)
        coEvery { paginator.findStableLocatorForSearchResult(hit) } returns locator
        coEvery { paginator.findStablePageForLocator(locator) } returns 42
        session.open(null, null)
        session.draft = "needle"
        session.submit()
        advanceUntilIdle()
        fun select() {
            session.previewNative(session.select(0)!!, paginator, vertical = true) { _, _ -> error("pager") }
        }
        var commits = 0
        select()
        advanceUntilIdle()
        val first = session.verticalJump!!
        session.whenSettled(0) { commits++ }
        select()
        advanceUntilIdle()
        val second = session.verticalJump!!
        assertEquals(locator, second.target)
        first.finish()
        session.whenSettled(0) { commits++ }
        advanceUntilIdle()
        assertEquals(0, commits)
        second.finish()
        advanceUntilIdle()
        assertEquals(1, commits)
        assertEquals(null, session.verticalJump)
        select()
        advanceUntilIdle()
        val third = session.verticalJump!!
        session.whenSettled(0) { commits++ }
        session.interrupt()
        third.finish()
        advanceUntilIdle()
        assertEquals(1, commits)
        assertTrue(session.dragged)
        assertTrue(session.mark != null)
    }

    @Test
    fun `paginated navigation asks paginator for target page and invokes suspend scroll callback`() = runTest {
        val hit = searchResult(chapter = 0, chunk = 0, occurrence = 0)
        val session = EpubSearchSession(this) { listOf(hit) }
        val paginator = mockk<BookPaginator>()
        val locator = Locator(0, 1, 4)
        coEvery { paginator.findStableLocatorForSearchResult(hit) } returns locator
        coEvery { paginator.findStablePageForLocator(locator) } returns 42
        val pages = mutableListOf<Int>()
        session.previewNative(hit, paginator, vertical = false) { page, target ->
            assertEquals(locator, target)
            pages.add(page)
        }
        advanceUntilIdle()
        assertEquals(listOf(42), pages)
    }

    @Test
    fun `highlight script carries the hit quote so a drifted text still lands on it`() {
        val quoted = searchResult(chapter = 1, chunk = 2, occurrence = 3, quote = "gamma needle delta")
        val results = listOf(quoted, searchResult(chapter = 1, chunk = 2, occurrence = 4))

        val script = epubSearchHighlightAndScrollScript(results, quoted)

        assertTrue(script.contains("clearSearchHighlights()"))
        assertTrue(!script.contains("highlightAllOccurrences"))
        assertTrue(script.contains("scrollToChunkOccurrence(2, 0, 'gamma needle delta')"))
    }

    @Test
    fun `navigation ignores out of bounds search result index`() = runTest {
        val session = EpubSearchSession(this) { emptyList() }
        assertEquals(null, session.select(0))
        assertEquals(null, session.webJump)
        assertEquals(-1, session.state.currentSearchResultIndex)
    }

    private fun writeChapter(root: java.io.File, relativePath: String, html: String) {
        val file = java.io.File(root, relativePath)
        file.parentFile?.mkdirs()
        file.writeText(html)
    }

    private fun epubBook(root: java.io.File, chapters: List<EpubChapter>): EpubBook =
        EpubBook(
            fileName = "test.epub",
            title = "Test",
            author = "Author",
            language = "en",
            coverImage = null,
            chapters = chapters,
            extractionBasePath = root.absolutePath
        )

    private fun chapter(id: String, title: String, path: String): EpubChapter =
        EpubChapter(
            chapterId = id,
            absPath = path,
            title = title,
            htmlFilePath = path,
            plainTextContent = "",
            htmlContent = ""
        )

    private fun searchResult(
        chapter: Int,
        chunk: Int,
        occurrence: Int,
        quote: String = "",
    ): SearchResult =
        SearchResult(
            locationInSource = chapter,
            locationTitle = "Chapter $chapter",
            snippet = buildAnnotatedString { append("snippet") },
            query = "needle",
            occurrenceIndexInLocation = occurrence,
            chunkIndex = chunk,
            matchQuote = quote,
        )
}

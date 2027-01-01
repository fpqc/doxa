package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.text.buildAnnotatedString
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.mockk.coEvery
import io.github.fpqc.doxa.shared.SearchResult
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.EpubChapter
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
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
    fun `search reaches late paragraphs`() = runTest {
        val root = temp.newFolder("chunked")
        val paragraphs = (1..25).joinToString("") { index ->
            if (index == 22) "<p>late target appears here</p>" else "<p>filler $index</p>"
        }
        writeChapter(root, "chapter.xhtml", "<html><body>$paragraphs</body></html>")
        val book = epubBook(root, listOf(chapter("ch1", "Chunky", "chapter.xhtml")))

        val result = createEpubSearcher(book)("target").single()

        assertEquals(0, result.occurrenceIndexInLocation)
        assertEquals("Chunky", result.locationTitle)
    }

    @Test
    fun `search counts occurrences across a long wrapped chapter`() = runTest {
        val root = temp.newFolder("wrapped")
        val paragraphs = (1..25).joinToString("") { index ->
            if (index == 22) "<p>late target appears here</p>" else "<p>filler $index</p>"
        }
        // Standard Ebooks layout: the whole chapter is one passthrough container.
        writeChapter(root, "chapter.xhtml", "<html><body><div class=\"chapter\">$paragraphs</div></body></html>")
        val book = epubBook(root, listOf(chapter("ch1", "Wrapped", "chapter.xhtml")))

        val result = createEpubSearcher(book)("target").single()

        assertEquals("Wrapped", result.locationTitle)
        assertEquals(0, result.occurrenceIndexInLocation)
        val all = createEpubSearcher(book)("filler")
        assertEquals((0 until 24).toList(), all.map { it.occurrenceIndexInLocation })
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
        val moves = EpubViewportMoves()
        fun select() {
            session.previewNative(session.select(0)!!, paginator, vertical = true, moves = moves) { _, _ -> error("pager") }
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
    fun anotherJumpSupersedesSearchBeforeThePageResolves() = runTest {
        val hit = searchResult(chapter = 0, chunk = 0, occurrence = 0)
        val session = EpubSearchSession(this) { listOf(hit) }
        val paginator = mockk<BookPaginator>()
        val locator = Locator(0, 1, 4)
        val ready = CompletableDeferred<Int>()
        val entered = CompletableDeferred<Unit>()
        coEvery { paginator.findStableLocatorForSearchResult(hit) } returns locator
        coEvery { paginator.findStablePageForLocator(locator) } coAnswers {
            entered.complete(Unit)
            withContext(NonCancellable) { ready.await() }
        }
        session.open(null, null)
        session.draft = "needle"
        session.submit()
        advanceUntilIdle()
        val moves = EpubViewportMoves()
        val pages = mutableListOf<Int>()
        session.previewNative(session.select(0)!!, paginator, vertical = false, moves = moves) { page, _ ->
            pages.add(page)
        }
        entered.await()
        session.whenSettled(0) { error("committed superseded search") }
        moves.launch(this) { pages.add(4) }.join()
        ready.complete(99)
        advanceUntilIdle()
        assertEquals(listOf(4), pages)
        assertEquals(null, session.landing)
        assertEquals(null, session.mark)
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
        session.previewNative(hit, paginator, vertical = false, moves = EpubViewportMoves()) { page, target ->
            assertEquals(locator, target)
            pages.add(page)
        }
        advanceUntilIdle()
        assertEquals(listOf(42), pages)
    }

    @Test
    fun `navigation ignores out of bounds search result index`() = runTest {
        val session = EpubSearchSession(this) { emptyList() }
        assertEquals(null, session.select(0))
        assertEquals(null, session.verticalJump)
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

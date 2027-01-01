package io.github.fpqc.doxa

import android.net.Uri
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchHit
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LibrarySearchDeepLinkTest {

    private fun hit(
        chapter: Int? = null,
        page: Int? = null,
    ) = SharedGlobalSearchHit(
        bookId = "b1",
        chunkIndex = 0,
        locator = ReaderLocator(chapterIndex = chapter, pageIndex = page),
        snippet = "snippet",
        score = 1.0,
        chapterIndex = chapter,
        pageIndex = page,
    )

    private fun recent(
        chapter: Int? = null,
        page: Int? = null,
        cfi: String? = null,
    ) = RecentFileItem(
        bookId = "b1",
        uriString = null,
        type = FileType.EPUB,
        displayName = "b1.epub",
        timestamp = 1L,
        lastChapterIndex = chapter,
        lastPage = page,
        lastPositionCfi = cfi,
    )

    @Test
    fun `epub target prefers hit chapter then resume then start`() {
        assertEquals(4, libraryHitEpubTargetChapter(hit(chapter = 4), resumeChapter = 9))
        assertEquals(9, libraryHitEpubTargetChapter(hit(), resumeChapter = 9))
        assertEquals(0, libraryHitEpubTargetChapter(hit(), resumeChapter = null))
        assertEquals(0, libraryHitEpubTargetChapter(hit(chapter = -3), resumeChapter = null))
    }

    @Test
    fun `pdf target prefers page then slide chapter then resume`() {
        assertEquals(7, libraryHitPdfTargetPage(hit(page = 7, chapter = 2), resumePage = 1))
        // PPTX indexes slides on the chapter axis but opens in the PDF viewer.
        assertEquals(2, libraryHitPdfTargetPage(hit(chapter = 2), resumePage = 1))
        assertEquals(1, libraryHitPdfTargetPage(hit(), resumePage = 1))
        assertNull(libraryHitPdfTargetPage(hit(), resumePage = null))
    }

    @Test
    fun `resume and jump origin require a complete original-file position`() {
        assertNull(libraryHitEpubOrigin(recent()))
        assertNull(libraryHitEpubOrigin(null))
        val old = recent(chapter = 3, cfi = "cfi-1").copy(locatorBlockIndex = 6, locatorCharOffset = 17)
        assertNull(libraryHitEpubOrigin(old))
        val locator = io.github.fpqc.doxa.paginatedreader.Locator(3, 6, 17)
        val saved = old.copy(lastPositionCfi = SourceResume(locator, "cfi-1").encode())
        assertNull(SourceResume.read(saved.copy(lastChapterIndex = 4)))
        assertNull(SourceResume.read(saved.copy(locatorBlockIndex = null)))
        assertNull(SourceResume.read(saved.copy(locatorCharOffset = 18)))
        val paginated = SourceResume(locator, null)
        assertEquals(paginated, SourceResume.read(old.copy(lastPositionCfi = paginated.encode())))
        val source = io.github.fpqc.doxa.epub.SourcePoint(3, 177)
        val resume = SourceResume.authored(source)
        val exact = old.copy(lastPositionCfi = resume.encode(), locatorBlockIndex = 0, locatorCharOffset = 177)
        assertEquals(resume, SourceResume.read(exact))
        assertNull(SourceResume.read(exact.copy(locatorCharOffset = 17)))
        assertNull(SourceResume.read(exact.copy(locatorBlockIndex = 6)))
        assertNull(SourceResume.read(exact.copy(lastChapterIndex = 2)))
        assertEquals(source, SourceResume.seed(resume.locator, libraryHitEpubOrigin(exact)?.cfi))
        val origin = libraryHitEpubOrigin(saved)
        assertEquals(3, origin?.chapterIndex)
        assertEquals("cfi-1", origin?.cfi)
    }

    @Test fun searchTargetKeepsTheOriginalEpubPositionSeparateFromTheHit() {
        val saved = recent(3, cfi = SourceResume(Locator(3, 2, 10), "saved").encode())
            .copy(locatorBlockIndex = 2, locatorCharOffset = 10)
        val link = SharedLibrarySearchDeepLink("b1", "words",
            hit().copy(locator = ReaderLocator(blockIndex = -1, charOffset = 42, cfi = "hit")))
        val target = requireNotNull(link.openTarget(mockk<Uri>(), recent(), saved))
        assertEquals(Locator(3, 0, 42), target.initialLocatorOverride)
        assertEquals("hit", target.initialCfiOverride)
        assertEquals(link.copy(epubOrigin = libraryHitEpubOrigin(saved)), target.librarySearchDeepLink)
    }

    @Test fun searchMapsSlidesToPagesAndLeavesUnsupportedFormatsToTheLibrary() {
        val uri = mockk<Uri>()
        val link = SharedLibrarySearchDeepLink("b1", "words", hit(chapter = 4))
        val target = requireNotNull(link.openTarget(uri, recent().copy(type = FileType.PPTX), recent(page = 9)))
        assertEquals(4, target.initialPageOverride)
        assertEquals(true, target.isInitialPageExplicit)
        assertEquals(link.copy(pdfOriginPage = 9), target.librarySearchDeepLink)
        assertNull(link.openTarget(uri, recent().copy(type = FileType.UNKNOWN), null))
    }
}

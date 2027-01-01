package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.AiDefinitionResult
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubAiCommandsTest {
    @Test fun nativeLocatorOverridesBothChapterAndOffsetWithoutQueryingPager() {
        val pages = mockk<BookPaginator>()
        val target = EpubAiTarget(pages, 8, 1, true, Locator(2, 1, 67))
        assertEquals(2, target.chapter)
        assertEquals(67, target.recapLimit())
        assertEquals(0, EpubAiTarget(pages, 8, 1, true, Locator(2, 0, -1)).recapLimit())
        assertNull(EpubAiTarget(null, 8, 1, true, Locator(2, 1, 67)).recapLimit())
    }

    @Test fun bothPageFallbacksUseChapterRelativePagesAndRejectUnknownSpreads() {
        val pages = mockk<BookPaginator>()
        every { pages.chapterStartPageIndices } returns ConcurrentHashMap(mapOf(2 to 5))
        every { pages.getCharactersScrolledInChapter(2, 3) } returns 123L
        every { pages.findChapterIndexForPage(8) } returns 2
        every { pages.findChapterIndexForPage(9) } returns null
        assertEquals(123, EpubAiTarget(pages, 8, 2, true, null).recapLimit())
        assertEquals(123, EpubAiTarget(pages, 8, 3, false, null).recapLimit())
        val missing = EpubAiTarget(pages, 9, 3, false, null)
        assertNull(missing.chapter)
        assertEquals(3, missing.display)
        assertNull(missing.recapLimit())
    }

    @Test fun dismissAndRepeatedLookupRejectLateTokensAndErrors() = runTest {
        val request = EpubDefinition()
        val old = CompletableDeferred<(AiDefinitionResult) -> Unit>()
        request.start(this, "same") { old.complete(it); CompletableDeferred<Unit>().await() }
        val stale = old.await()
        request.start(this, "same") { emit ->
            stale(AiDefinitionResult(error = "late"))
            emit(AiDefinitionResult(definition = "new "))
            emit(AiDefinitionResult(definition = "answer"))
        }
        assertTrue(request.loading)
        testScheduler.advanceUntilIdle()
        assertEquals("new answer", request.result?.definition)
        assertFalse(request.loading)
        request.dismiss()
        stale(AiDefinitionResult(definition = "late"))
        testScheduler.advanceUntilIdle()
        assertNull(request.word)
        assertNull(request.result)
    }
}

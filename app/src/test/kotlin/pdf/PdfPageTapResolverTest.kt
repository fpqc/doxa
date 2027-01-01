package io.github.fpqc.doxa.pdf

import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PdfPageTapResolverTest {
    private val rect = Rect(10, 10, 20, 20)
    private val point = Offset(13f, 16f)
    private val bounds = PdfIntBounds(10, 10, 20, 20)

    private fun comment(index: Int, subtype: Int = 1) =
        EmbeddedAnnotation(index, subtype, RectF(rect), null, null, null, null)

    private fun highlight(id: String) = PdfUserHighlight(
        id = id, pageIndex = 0, bounds = emptyList(), color = PdfHighlightColor.YELLOW,
        text = id, range = 0 to 1, identity = null,
    ) to listOf(rect)

    private val comments = listOf(comment(1) to rect, comment(2) to rect, comment(3, 2) to rect)
    private val notes = listOf(highlight("one"), highlight("two"))
    private val link = PageLink(bounds, bounds, "example", 0, LinkSource.ANNOTATION)
    private val links = listOf(link, link.copy(destPageIdx = 1))

    @Test
    fun nativeLinksWinOverActionsAndComments() {
        fun hit(native: PdfNativeTapResult) =
            resolvePdfTapHit(point, native, comments, notes, links, 0f, 0f)

        assertEquals(PdfTapHit.Destination(7), hit(PdfNativeTapResult("PAGE:7", true)))
        assertEquals(PdfTapHit.Url("a:b"), hit(PdfNativeTapResult("URI:a:b", true)))
        assertEquals(PdfTapHit.Refresh, hit(PdfNativeTapResult("PAGE:-1", true)))
        assertEquals(PdfTapHit.Comment(comment(2), rect), hit(PdfNativeTapResult("PAGE:4", true, false)))
    }

    @Test
    fun fallbackUsesLastCommentThenLastNoteThenFirstLink() {
        val hit = resolvePdfTapHit(point, null, comments, notes, links, 0f, 0f)
        assertEquals(PdfTapHit.Comment(comment(2), rect), hit)
        assertEquals(PdfTapHit.Note("two"), resolvePdfTapHit(point, null, comments.takeLast(1), notes, links, 0f, 0f))
        fun fallback(entries: List<PageLink>) =
            resolvePdfTapHit(point, null, emptyList(), emptyList(), entries, 0f, 0f)
        assertEquals(PdfTapHit.Destination(0), fallback(links))
        assertEquals(PdfTapHit.Url("example"), fallback(listOf(link.copy(destPageIdx = -1))))
        assertEquals(PdfTapHit.Consumed, fallback(listOf(link.copy(url = null, destPageIdx = null))))
        assertEquals(PdfTapHit.Background, fallback(emptyList()))
    }

    @Test
    fun reversedCommentUsesOriginalAnchorAndExclusiveRightEdgeWhileNoteIsInclusive() {
        val reversed = Rect(20, 20, 10, 10)
        fun hit(x: Float) = resolvePdfTapHit(
            Offset(x, 16f), null, listOf(comment(1) to reversed), notes, links, 2f, 2f,
        )
        assertSame(reversed, (hit(21.9f) as PdfTapHit.Comment).anchor)
        assertEquals(PdfTapHit.Note("two"), hit(22f))
        assertEquals(PdfTapHit.Background, hit(22.1f))
    }

    @Test
    fun virtualBlankNeverOpensSourceAndCancelledSourceNeverFallsBack() = runTest {
        val document = object : ReaderDocument {
            override suspend fun getPageCount() = 1
            override suspend fun getTableOfContents() = emptyList<Nothing>()
            override suspend fun openPage(pageIndex: Int): ReaderPage =
                throw CancellationException("source replaced")
            override fun close() = Unit
        }
        assertNull(document.lookupPdfNativeTap(null, 40, 60, 0, point))
        try {
            document.lookupPdfNativeTap(0, 40, 60, 0, point)
            fail("A retired page must not dispatch a background tap")
        } catch (expected: CancellationException) {
            assertEquals("source replaced", expected.message)
        }
    }
}

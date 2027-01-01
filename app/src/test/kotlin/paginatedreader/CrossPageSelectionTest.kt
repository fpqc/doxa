package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest

class CrossPageSelectionTest {
    private val state = CrossPageSelection()
    private val edge = ParagraphBlock(
        content = AnnotatedString("three words here"), blockIndex = 5, cfi = "a", startCharOffsetInSource = 23
    )
    private val selection = PaginatedSelection(
        startBlockIndex = 5, endBlockIndex = 5, startBaseCfi = "a", endBaseCfi = "a",
        startOffset = 6, endOffset = 13, text = "words h", rect = Rect.Zero,
        startPageIndex = 9, endPageIndex = 9, startBlockCharOffset = 23, endBlockCharOffset = 23,
        textPerBlock = mapOf("9_5_23" to "words h")
    )

    @Test
    fun targetCanAttachAfterASlowTurnAndReplacementCancelsTheWait() = runTest {
        val layout = mutableStateOf<String?>(null)
        val active = mutableStateOf<PaginatedSelection?>(selection)
        fun turn(): PendingCrossPageSelection {
            state.observeEdge(9, selection, edge, true)
            state.onTurn(9, 10, 9)
            return requireNotNull(state.requestFor(10))
        }

        val first = turn()
        val wait = async { state.awaitTarget(first, { active.value }) { layout.value } }
        kotlinx.coroutines.delay(2_000)
        assertFalse(wait.isCompleted)
        layout.value = "placed"
        Snapshot.sendApplyNotifications()
        assertEquals("placed", wait.await())
        assertNull(state.requestFor(10))

        layout.value = null
        val second = turn()
        val stale = async { state.awaitTarget(second, { active.value }) { layout.value } }
        kotlinx.coroutines.yield()
        active.value = null
        Snapshot.sendApplyNotifications()
        assertNull(stale.await())
        assertNull(state.requestFor(10))
    }

    @Test
    fun twoPageTurnContinuesOnlyOnFirstIncomingBookPageAndKeepsSourceOffsets() {
        state.observeEdge(9, selection, edge, true)
        state.onTurn(4, 5, 9)
        assertNull(state.requestFor(11))
        val request = requireNotNull(state.requestFor(10))
        assertTrue(state.consume(request, selection))
        assertFalse(state.consume(request, selection))
        val incoming = ParagraphBlock(
            content = AnnotatedString("abcdefghijkl, rest"), blockIndex = 0, cfi = "b", startCharOffsetInSource = 70
        )
        val extended = request.extend(incoming, crossPagePrefixEnd(incoming.content.text), Rect.Zero)
        assertEquals("words h abcdefghijkl", extended.text)
        assertEquals(9, extended.startPageIndex)
        assertEquals(10, extended.endPageIndex)
        assertEquals(23, extended.startBlockCharOffset)
        assertEquals(70, extended.endBlockCharOffset)
        assertEquals(6, extended.startOffset)
        assertEquals(12, extended.endOffset)
        assertEquals(1, selection.textPerBlock.size)
    }

    @Test
    fun wrongFragmentEarlyEndOrReleasedSelectionDoNotArm() {
        for (candidate in listOf(selection.copy(endBlockCharOffset = 0), selection.copy(endOffset = 12))) {
            state.observeEdge(9, candidate, edge, true)
            state.onTurn(9, 10, 9)
            assertNull(state.requestFor(10))
        }
        state.observeEdge(9, selection, edge, true)
        state.observeEdge(9, null, edge, false)
        state.onTurn(9, 10, 9)
        assertNull(state.requestFor(10))
    }

    @Test
    fun wrongOutgoingPageOrSkippedSpreadConsumesTheTrigger() {
        state.observeEdge(9, selection, edge, true)
        state.onTurn(5, 6, 10)
        assertNull(state.requestFor(10))
        assertNull(state.requestFor(11))
        state.observeEdge(9, selection, edge, true)
        state.onTurn(9, 11, 9)
        assertNull(state.requestFor(10))
        state.onTurn(9, 10, 9)
        assertNull(state.requestFor(10))
    }

    @Test
    fun reversalWhileWaitingForLayoutCannotCompleteANewerRequest() {
        state.observeEdge(9, selection, edge, true)
        state.onTurn(9, 10, 9)
        val old = requireNotNull(state.requestFor(10))
        state.onTurn(10, 9, 10)
        assertNull(state.requestFor(10))
        state.observeEdge(9, selection, edge, true)
        state.onTurn(9, 10, 9)
        assertFalse(state.consume(old, selection))
        assertTrue(state.consume(requireNotNull(state.requestFor(10)), selection))
    }

    @Test
    fun dismissalOrReplacementDuringLayoutWaitExpiresTheRequest() {
        for (current in listOf(null, selection.copy(), selection.copy(startOffset = 1))) {
            state.observeEdge(9, selection, edge, true)
            state.onTurn(9, 10, 9)
            val waiting = requireNotNull(state.requestFor(10))
            assertFalse(state.consume(waiting, current))
            assertNull(state.requestFor(10))
        }
    }

    @Test
    fun movingBackFromTheEdgeDisarmsTheTurn() {
        state.observeEdge(9, selection, edge, true)
        state.observeEdge(9, selection.copy(endOffset = 9), edge, true)
        state.onTurn(9, 10, 9)
        assertNull(state.requestFor(10))
    }

    @Test
    fun prefixKeepsTenCharacterFallbackWithoutALaterBoundary() {
        assertEquals(0, crossPagePrefixEnd(""))
        assertEquals(3, crossPagePrefixEnd("end"))
        assertEquals(10, crossPagePrefixEnd("abcdefghijkl"))
    }
}

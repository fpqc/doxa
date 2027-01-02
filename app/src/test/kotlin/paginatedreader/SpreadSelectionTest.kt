package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.IntSize
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpreadSelectionTest {
    private val visible = listOf(7, 8)
    private val state = PageSelection()
    private val cfi = "epubcfi(/6/2[chapter_one]!/4/2)"

    private fun page(page: Int, x: Float, text: String, offset: Int, stable: Boolean = false) {
        val content = AnnotatedString(text)
        val block = ParagraphBlock(content = content, blockIndex = 5, cfi = cfi, startCharOffsetInSource = offset)
        val origin = Offset(x, 10f)
        val coords = mockk<LayoutCoordinates>()
        every { coords.isAttached } returns true
        every { coords.size } returns IntSize(80, 20)
        every { coords.localToWindow(any()) } answers { firstArg<Offset>() + origin }
        every { coords.windowToLocal(any()) } answers { firstArg<Offset>() - origin }
        val layout = mockk<TextLayoutResult>(relaxed = true)
        every { layout.layoutInput.text } returns content
        every { layout.getOffsetForPosition(any()) } answers { firstArg<Offset>().x.toInt() }
        every { layout.getBoundingBox(any()) } returns Rect(0f, 0f, 2f, 10f)
        val key = if (stable) textBlockLayoutKey(cfi, page, block) else legacyTextBlockLayoutKey(cfi, page)
        state.layouts[key] = Triple(layout, coords, block)
    }

    @Test
    fun draggingOverSameParagraphOnSecondPageKeepsBothFragmentsAndSkipsPrefetchedNeighbour() {
        page(9, 100f, "other", 10)
        page(7, 0f, "first", 0)
        page(8, 100f, "later", 5)
        state.active = PaginatedSelection(
            5, 5, cfi, cfi, 1, 3, "ir", Rect.Zero, 7, 7, textPerBlock = mapOf("7_5_0" to "ir")
        )
        assertEquals(SelectionHandle.END, state.dragInSpread(visible, Offset(103f, 15f), SelectionHandle.END))
        val selected = checkNotNull(state.active)
        assertEquals(8, selected.endPageIndex)
        assertEquals(5, selected.endBlockCharOffset)
        assertEquals("irst lat", selected.text)
        assertEquals(mapOf("7_5_0" to "irst", "8_5_5" to "lat"), selected.textPerBlock)
        assertNull(state.dragInSpread(visible, Offset(103f, 15f), SelectionHandle.END))
    }

    @Test
    fun draggingPastStartSwapsHandlesInBookOrderOnRightToLeftSpread() {
        page(8, 0f, "later", 5, stable = true)
        page(7, 100f, "first", 0)
        state.active = PaginatedSelection(
            5, 5, cfi, cfi, 2, 4, "te", Rect.Zero, 8, 8, 5, 5, mapOf("8_5_5" to "te")
        )
        assertEquals(SelectionHandle.START, state.dragInSpread(visible, Offset(104f, 15f), SelectionHandle.END))
        val selected = checkNotNull(state.active)
        assertEquals(7, selected.startPageIndex)
        assertEquals(8, selected.endPageIndex)
        assertEquals("t la", selected.text)
    }

    @Test
    fun movingToAnotherFragmentAtTheSameLocalOffsetUpdatesTheSource() {
        page(7, 0f, "first", 0, stable = true)
        page(7, 100f, "later", 5, stable = true)
        state.active = PaginatedSelection(
            5, 5, cfi, cfi, 1, 3, "ir", Rect.Zero, 7, 7, textPerBlock = mapOf("7_5_0" to "ir")
        )
        assertEquals(SelectionHandle.END, state.dragInSpread(visible, Offset(103f, 15f), SelectionHandle.END))
        assertEquals(5, state.active?.endBlockCharOffset)
        assertEquals("irst lat", state.active?.text)
    }
}

package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionHandleDragsTest {
    private val drags = SelectionHandleDrags()
    private val anchor = Offset(10f, 20f)
    private val target = Offset(11f, 22f)

    @Test
    fun cancellationDropsMagnifierAndEdgeScrollBeforeAnotherDrag() = runBlocking {
        val pointer = launch(start = CoroutineStart.UNDISPATCHED) {
            drags.drag(SelectionHandle.START) { drag ->
                drag.move(anchor, target, -8f) { _, handle -> handle }
                awaitCancellation()
            }
        }
        val old = requireNotNull(drags.current)
        assertEquals(anchor, old.center)
        assertEquals(-8f, old.scrollDelta, 0f)
        pointer.cancelAndJoin()
        assertFalse(drags.dragging)
        drags.drag(SelectionHandle.END) { next ->
            assertFalse(next.center.isSpecified)
            assertEquals(0f, next.scrollDelta, 0f)
            drags.afterScroll(old) { _, _ -> error("Canceled frame updated the next selection") }
        }
        assertNull(drags.current)
    }

    @Test
    fun lateReleaseCannotEndReplacementDragOnSameHandle() = runBlocking {
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            drags.drag(SelectionHandle.START) { awaitCancellation() }
        }
        drags.drag(SelectionHandle.START) { next ->
            first.cancelAndJoin()
            assertSame(next, drags.current)
            assertTrue(drags.dragging)
        }
        assertFalse(drags.dragging)
    }

    @Test
    fun crossingTheOtherHandleKeepsTheLatestWindowTargetDuringScroll() {
        drags.drag(SelectionHandle.START) { drag ->
            drag.move(anchor, target, 4f) { _, _ -> SelectionHandle.END }
            assertEquals(SelectionHandle.END, drag.handle)
            drags.afterScroll(drag) { hit, handle ->
                assertEquals(target, hit)
                assertEquals(SelectionHandle.END, handle)
                SelectionHandle.START
            }
            assertEquals(SelectionHandle.START, drag.handle)
        }
        assertFalse(drags.dragging)
    }
}

package io.github.fpqc.doxa

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CloudActivityTest : CloudTextFixture() {
    @Test fun aCompletedBookCanStillBeInspectedWhenItsAnimationHasFinished() = runTest {
        val display = TransferDisplay(this)
        display.rows["book"] = TransferView("book", "Novel", false, TransferStep.ACTIVE)
        display.focus = "book"
        display.complete("book")
        advanceUntilIdle()
        assertTrue(display.rows.isEmpty())
        assertEquals(TransferStep.COMPLETE, display.find(display.focus)?.step)
        display.rows["book"] = TransferView("book", "Novel", true)
        assertEquals(TransferStep.QUEUED, display.find(display.focus)?.step)
        display.complete("book")
        assertTrue(display.recent.single().upload)
        display.clear()
        advanceUntilIdle()
        assertNull(display.focus)
        assertNull(display.find("book"))
        assertTrue(display.recent.isEmpty())
    }

    @Test fun activityIsBoundedAndNewestFirstWithOneEntryPerBook() = runTest {
        val display = TransferDisplay(this)
        for (id in (1..25).map(Int::toString) + "11") {
            display.rows[id] = TransferView(id, "Book $id", false)
            display.complete(id)
        }
        advanceUntilIdle()
        assertEquals(20, display.recent.size)
        assertEquals("11", display.recent.first().id)
        assertEquals("25", display.recent[1].id)
        assertEquals(20, display.recent.distinctBy { it.id }.size)
        assertNull(display.find("1"))
        display.forget("11")
        assertNull(display.find("11"))
        assertEquals("25", display.recent.first().id)
    }
}

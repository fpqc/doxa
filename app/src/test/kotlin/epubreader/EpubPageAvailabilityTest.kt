package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.ReadingSpreads
import io.github.fpqc.doxa.shared.ReaderLocator
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpubPageAvailabilityTest {
    @Test fun estimatesNotifyOnlyWhenReadinessOrReturnVisibilityChanges() {
        val count = mutableIntStateOf(0)
        val ready = hasPages { count.intValue }
        val visit = EpubReturnVisit()
        val trail = EpubJumpTrail()
        val origin = ReaderLocator(pageIndex = 4, chapterIndex = 0)
        trail.record(origin, origin.copy(pageIndex = 0), 1, visit) { null }
        val marker = visit.markerState(trail.history) { count.intValue }
        val invalid = mutableSetOf<String>()
        val markInvalid: (String) -> Unit = { invalid.add(it) }
        val observer = SnapshotStateObserver { it() }
        Snapshot.sendApplyNotifications()
        observer.start()
        try {
            fun change(pages: Int, vararg expected: String) {
                invalid.clear()
                observer.observeReads("ready", markInvalid) { ready.value }
                observer.observeReads("marker", markInvalid) { marker.value }
                count.intValue = pages
                Snapshot.sendApplyNotifications()
                assertEquals(expected.toSet(), invalid)
            }
            change(1, "ready")
            change(4)
            change(5, "marker")
            assertEquals(origin, marker.value)
            change(30)
            change(4, "marker")
            assertNull(marker.value)
            change(0, "ready")
        } finally {
            observer.stop()
            observer.clear()
        }
    }

    @Test fun speechUsesTheCountAtLookupEvenWhenItChangedAfterComposition() {
        var pages = 2
        val book = mockk<BookPaginator> {
            every { totalPageCount } answers { pages }
            every { spreads } returns ReadingSpreads()
            every { findPageForCfiAndOffset(1, "cfi", 5) } returns 9
        }
        assertEquals(0, book.speechTargetSpread(1, "cfi", 5, paired = true))
        pages = 12
        assertEquals(4, book.speechTargetSpread(1, "cfi", 5, paired = true))
        assertEquals(9, book.speechTargetSpread(1, "cfi", 5, paired = false))
    }
}

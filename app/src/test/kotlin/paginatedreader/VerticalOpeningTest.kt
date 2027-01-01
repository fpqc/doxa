package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import org.junit.Assert.assertEquals
import org.junit.Test

class VerticalOpeningTest {
    @Test fun scrollingOnlyChangesTheNextLayoutsOpeningPosition() {
        val locator = mutableStateOf<Locator?>(null)
        val page = mutableStateOf(7)
        val next = Locator(2, 1, 26)
        val observer = SnapshotStateObserver { it() }
        val invalid = mutableSetOf<String>()
        Snapshot.sendApplyNotifications()
        observer.start()
        try {
            observer.observeReads("surface", { invalid.add(it) }) {
                assertEquals(null to 7, verticalOpening(locator, page))
            }
            observer.observeReads("readout", { invalid.add(it) }) { page.value }
            locator.value = next
            page.value = 16
            Snapshot.sendApplyNotifications()
            assertEquals(setOf("readout"), invalid)
            assertEquals(next to 16, verticalOpening(locator, page))
        } finally {
            observer.stop()
            observer.clear()
        }
    }
}

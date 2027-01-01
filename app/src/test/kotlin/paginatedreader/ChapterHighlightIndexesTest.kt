package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ChapterHighlightIndexesTest {
    @Test fun publishingAnIndexWakesOnlyThePagesWaitingForThatChapter() {
        val indexes = ChapterHighlightIndexes()
        val observer = SnapshotStateObserver { it() }
        val invalid = mutableSetOf<Int>()
        val paragraph = SemanticParagraph(
            text = "on the first page", spans = emptyList(), style = CssStyle(),
            elementId = null, cfi = "/4/2", startCharOffsetInSource = 0, blockIndex = 0,
        )
        val index = requireNotNull(EpubChapterTextIndex.of(3, listOf(paragraph)))
        Snapshot.sendApplyNotifications()
        observer.start()
        try {
            for (chapter in 1..4) {
                observer.observeReads(chapter, { invalid.add(it) }) {
                    assertNull(indexes.forChapter(chapter))
                }
            }
            // Compose completes the frame that created the observation before the index lands.
            Snapshot.notifyObjectsInitialized()
            indexes.index(3, index)
            Snapshot.sendApplyNotifications()
            assertEquals(setOf(3), invalid)
            assertSame(index, indexes.forChapter(3))
            assertNull(indexes.forChapter(2))
            assertNull(ChapterHighlightIndexes().forChapter(3))
        } finally {
            observer.stop()
            observer.clear()
        }
    }
}

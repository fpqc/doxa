package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import io.github.fpqc.doxa.shared.HighlightColor
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.UserHighlight
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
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

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun laterTextOnlyQuoteInAnIndexedChapterIsRepairedExactlyOnce() = runTest {
        val paragraph = SemanticParagraph(
            text = "alpha beta gamma alpha", spans = emptyList(), style = CssStyle(),
            elementId = null, cfi = "/4/2", startCharOffsetInSource = 0, blockIndex = 0,
        )
        val indexes = ChapterHighlightIndexes()
        indexes.index(3, requireNotNull(EpubChapterTextIndex.of(3, listOf(paragraph))))
        val first = UserHighlight(
            "first", "", "alpha", HighlightColor.YELLOW, 3,
            locator = ReaderLocator(chapterIndex = 3, startOffset = 0, endOffset = 5),
        )
        val marks = mutableStateListOf(first)
        val repaired = mutableListOf<String>()
        backgroundScope.launch {
            indexes.reconcile({ marks }, { error("already indexed") }) { batch ->
                for (item in batch) {
                    repaired.add(item.id)
                    marks[marks.indexOfFirst { it.id == item.id }] = item
                }
            }
        }
        runCurrent()
        val late = UserHighlight(
            "late", "", "beta", HighlightColor.YELLOW, 3,
            locator = ReaderLocator(chapterIndex = 3, textQuote = "beta"),
        )
        // Existing coordinates may come from a different projection. Arrival alone is
        // not a reason to overwrite them or to change a source-addressed record.
        val positioned = first.copy(id = "positioned", text = "gamma")
        val source = late.copy(id = "source", locator = late.locator.copy(cfi = "doxa-source-v1:range:0:0"))
        val ambiguous = late.copy(id = "repeated", text = "alpha", locator = ReaderLocator(chapterIndex = 3))
        marks.addAll(listOf(late, positioned, source, ambiguous))
        Snapshot.sendApplyNotifications()
        runCurrent()
        assertEquals(listOf("late"), repaired)
        assertEquals(6, marks[1].locator.startOffset)
        assertEquals(10, marks[1].locator.endOffset)
        assertEquals(positioned, marks[2])
        assertEquals(source, marks[3])
        assertEquals(ambiguous, marks[4])
        marks[1] = marks[1].copy(note = "mine")
        marks.removeAt(0)
        Snapshot.sendApplyNotifications()
        runCurrent()
        assertEquals(listOf("late"), repaired)
        assertEquals("mine", marks[0].note)
    }
}

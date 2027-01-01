package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.shared.HighlightColor
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class AnnotationSessionTest {
    private val mark = UserHighlight("id", "outer", "Test", HighlightColor.YELLOW, 0)
    private val first = AnnotationRecords(listOf(mark))

    @Test fun editedCollectionSkipsItsEchoAndAnOldDrawerRowUsesTheCurrentId() = runTest {
        val session = AnnotationSession(first, AnnotationWrites(this)) { _, _ -> }
        session.attach(null)
        val shown = session.highlights.single()
        session.highlights[0] = shown.copy(note = "updated")
        session.restyle(shown, HighlightStyle.STRIKETHROUGH)
        assertEquals("updated", session.highlights.single().note)
        session.remove(shown)
        var pinsChecked = false
        session.attachSnapshots(null, marks = { error("stale highlight echo") }, pins = {
            pinsChecked = true
            emptySet()
        })
        assertTrue(pinsChecked)
        assertTrue(session.highlights.isEmpty())
    }

    @Test fun lateSnapshotCannotResurrectDeletedMarks() = runTest {
        val saves = mutableListOf<AnnotationRecords>()
        val session = AnnotationSession(AnnotationRecords(), AnnotationWrites(this)) { _, next -> saves += next }
        session.attach(null, first)
        assertEquals(first.highlights, session.highlights.toList())
        session.highlights.clear()
        session.attach(null, first)
        assertTrue(session.highlights.isEmpty())
        assertEquals(listOf(AnnotationRecords()), saves)
    }

    @Test fun delayedWriteAndRetargetKeepLatestEdit() = runTest {
        val gate = CompletableDeferred<Unit>()
        val queue = AnnotationWrites(this)
        val notes = mutableListOf<String?>()
        val session = AnnotationSession(first, queue) { _, next ->
            gate.await()
            notes += next.highlights.single().note
        }
        session.attach(null)
        session.highlights[0] = mark.copy(note = "one")
        session.capture()
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) { session.attach(null) }
        session.highlights[0] = mark.copy(note = "two")
        session.capture()
        val latest = launch(start = CoroutineStart.UNDISPATCHED) { session.attach(null) }
        assertFalse(latest.isCompleted)
        gate.complete(Unit)
        joinAll(waiting, latest)
        assertEquals(listOf("one", "two"), notes)
        assertEquals("two", session.export().single().note)
    }
}

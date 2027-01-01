package io.github.fpqc.doxa.tts

import org.junit.Assert.*
import org.junit.Test

class DeviceSpeechQueueTest {
    private val queue = DeviceSpeechQueue()

    @Test fun delayedStartRangeAndCompletionCannotRewindTheNextSentence() {
        val first = queue.begin(12, 5, 3)
        val next = requireNotNull(queue.lookahead(8))
        assertTrue(queue.start(first))
        assertTrue(queue.range(first, 4, 11))
        assertEquals(7, queue.offset)
        assertFalse(queue.start(first))
        assertEquals(7, queue.offset)
        assertTrue(queue.done(first))
        assertFalse(queue.done(first))
        assertFalse(queue.start(first))
        assertFalse(queue.range(first, 0, 11))
        assertFalse(queue.owns(first))
        assertTrue(queue.start(next))
        assertEquals(0, queue.offset)
        assertEquals(7, queue.lookahead(8)?.chunkIndex)
        assertNull(queue.lookahead(8))
    }

    @Test fun queuedStartBeforePriorDoneStillAllowsExactlyOneSuccessor() {
        val first = queue.begin(6, 0, 0)
        val next = requireNotNull(queue.lookahead(4))
        assertTrue(queue.owns(next))
        assertTrue(queue.start(next))
        assertFalse(queue.done(first))
        assertEquals(2, queue.lookahead(4)?.chunkIndex)
        assertNull(queue.lookahead(4))
        assertFalse(queue.start(first))
    }

    @Test fun interruptedSpeechKeepsItsOffsetButCannotAcceptItsOldCallbacksAfterResume() {
        val stale = queue.begin(1, 7, 0)
        assertTrue(queue.start(stale))
        assertTrue(queue.range(stale, 5, 12))
        assertFalse(queue.range(stale, 12, 12))
        queue.pause()
        assertEquals(5, queue.offset)
        assertFalse(queue.owns(stale))
        val resumed = queue.begin(2, 7, queue.offset)
        assertFalse(queue.start(stale))
        assertFalse(queue.done(stale))
        assertTrue(queue.start(resumed))
        assertEquals(5, queue.offset)
        assertNull(queue.lookahead(8))
        assertTrue(queue.done(resumed))
        assertFalse(queue.hasNext)
        queue.reset()
        assertEquals(0, queue.offset)
    }
}

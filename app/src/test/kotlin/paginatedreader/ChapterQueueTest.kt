package io.github.fpqc.doxa.paginatedreader

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterQueueTest {
    private val browsing = MutableStateFlow(false)
    private val queue = ChapterQueue(browsing, 3)

    @Test
    fun openingBlocksBackgroundAndActiveWorkCountsUntilFinished() = runBlocking {
        queue.offer(2, 0)
        queue.offer(3, 4)
        queue.offer(1, 4)
        assertEquals(2, queue.take())
        queue.offer(2, 1)
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { queue.take() }
        assertFalse(waiting.isCompleted)
        queue.finish(2)
        assertEquals(1, withTimeout(3000) { waiting.await() })
        assertEquals(3, queue.take())
        queue.finish(3)
        assertFalse(queue.idle())
        queue.finish(1)
        assertTrue(queue.idle())
    }

    @Test
    fun browsingAllowsPromotionAndResumeWithoutDuplicateWork() = runBlocking {
        browsing.value = true
        queue.offer(1, 4)
        queue.offer(7, 10)
        val promoted = async(start = CoroutineStart.UNDISPATCHED) { queue.take() }
        assertFalse(promoted.isCompleted)
        queue.offer(7, 1)
        assertEquals(7, withTimeout(3000) { promoted.await() })
        queue.finish(7)
        val resumed = async(start = CoroutineStart.UNDISPATCHED) { queue.take() }
        assertFalse(resumed.isCompleted)
        browsing.value = false
        assertEquals(1, withTimeout(3000) { resumed.await() })
        queue.finish(1)
        assertTrue(queue.idle())
    }

    @Test
    fun cancelledWaiterDoesNotConsumeNextRequest() = runBlocking {
        async(start = CoroutineStart.UNDISPATCHED) { queue.take() }.cancelAndJoin()
        queue.offer(5, 1)
        assertEquals(5, withTimeout(3000) { queue.take() })
    }
}

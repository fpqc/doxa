package io.github.fpqc.doxa.mediaoverlay

import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayPlaybackRequest
import java.io.File
import java.util.concurrent.CompletableFuture
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NarrationLoadsTest {
    private val loads = NarrationLoads()
    private val request = SharedMediaOverlayPlaybackRequest("a", "A", 0, emptyList())
    private val a = File("a.epub")
    private val b = File("b.epub")

    private fun begin(file: File) = loads.issue(request, file).also { assertTrue(loads.begin(it)) }

    @Test
    fun explicitStopAndNewerPlayBothSupersedeQueuedBackgroundPlay() {
        val queued = loads.issue(request, a)
        loads.invalidate()
        loads.stop()
        assertFalse(loads.begin(queued))
        val older = loads.issue(request, b)
        val newer = begin(a)
        assertFalse(loads.begin(older))
        assertSame(newer, loads.current)
        loads.invalidate()
        assertFalse(loads.finishAttachment(newer, true))
    }

    @Test
    fun stopInvalidatesBeforeCancellationCallbackAndAllowsAnotherConnection() {
        val first = CompletableFuture<Unit>()
        begin(a)
        loads.binding(first)
        var lateAccepted = true
        first.whenComplete { _, _ -> lateAccepted = loads.finishBinding(first) }
        loads.stop()
        assertTrue(first.isCancelled)
        assertFalse(lateAccepted)
        assertNull(loads.current)
        val second = CompletableFuture<Unit>()
        loads.binding(second)
        begin(a)
        val newest = begin(b)
        assertFalse(loads.finishBinding(first))
        assertTrue(loads.finishBinding(second))
        assertSame(newest, loads.current)
    }

    @Test
    fun completedBindWaitingOnMainCannotReopenStoppedPlayback() {
        val first = CompletableFuture.completedFuture(Unit)
        begin(a)
        loads.binding(first)
        loads.stop()
        assertFalse(loads.finishBinding(first))
        assertFalse(loads.connecting)
    }

    @Test
    fun stopAndReplayOfSameRequestRejectsBothLateSuccessAndFailure() {
        val first = begin(a)
        assertTrue(loads.needsAttachment(first))
        loads.stop()
        val replay = begin(a)
        assertFalse(loads.finishAttachment(first, true))
        assertTrue(loads.needsAttachment(replay))
        assertTrue(loads.finishAttachment(replay, true))
        assertFalse(loads.finishAttachment(first, false))
        assertFalse(loads.needsAttachment(begin(a)))
    }

    @Test
    fun switchingBackWhileAnotherArchiveIsOpeningForcesReattach() {
        val initial = begin(a)
        assertTrue(loads.finishAttachment(initial, true))
        val other = begin(b)
        assertTrue(loads.needsAttachment(other))
        val last = begin(a)
        assertTrue(loads.needsAttachment(last))
        assertTrue(loads.finishAttachment(last, true))
        assertFalse(loads.finishAttachment(other, true))
        assertFalse(loads.needsAttachment(begin(a)))
    }

    @Test
    fun currentFailureAllowsRetry() {
        val first = begin(a)
        assertTrue(loads.finishAttachment(first, false))
        assertNull(loads.current)
        assertFalse(loads.finishAttachment(first, true))
        assertTrue(loads.needsAttachment(begin(a)))
    }

    @Test
    fun mainPlayCannotOvertakeStopAndDetachQueuedFromListen() {
        val queue = ArrayDeque<Runnable>()
        val calls = mutableListOf<String>()
        var onMain = false
        val commands = NarrationCommands({ onMain }, { queue.addLast(it) })
        commands.dispatch { calls.add("stop") }
        commands.dispatch { calls.add("detach") }
        onMain = true
        commands.dispatch { calls.add("play") }
        assertTrue(calls.isEmpty())
        while (queue.isNotEmpty()) queue.removeFirst().run()
        commands.dispatch { calls.add("speed") }
        org.junit.Assert.assertEquals(listOf("stop", "detach", "play", "speed"), calls)
    }
}

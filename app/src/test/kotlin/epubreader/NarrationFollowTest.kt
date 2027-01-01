package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayPlaybackState
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayProjection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NarrationFollowTest {
    private fun clip(chapter: Int) = SharedMediaOverlayProjection(0, 1, chapter, null)

    @Test fun advancingNarrationShowsChapterOnceWithoutSeekingBackToItsStart() = runTest {
        val follow = NarrationFollow(2)
        val shown = mutableListOf<Int>()
        follow.readerMoved(2) { error("Initial chapter") }
        follow.clip({ clip(3) }) { shown += it }
        follow.readerMoved(3) { error("Echo") }
        follow.clip({ clip(3) }) { shown += it }
        assertEquals(listOf(3), shown)
        var seeks = 0
        follow.readerMoved(7) { seeks++ }
        follow.readerMoved(7) { seeks++ }
        assertEquals(1, seeks)
        follow.clip({ clip(7) }) { error("Already at the selected chapter") }
        assertEquals(clip(7), follow.projection)
        follow.clip({ null }) { error("Stopped") }
        assertNull(follow.projection)
    }

    @Test fun readerNavigationSupersedesASuspendedClipEvenWhenReturningToTheSameChapter() = runTest {
        val follow = NarrationFollow(2)
        val gate = CompletableDeferred<Unit>()
        val pending = launch(start = CoroutineStart.UNDISPATCHED) {
            follow.clip({ gate.await(); clip(3) }) { error("Stale navigation") }
        }
        follow.readerMoved(6) {}
        follow.readerMoved(2) {}
        gate.complete(Unit)
        pending.join()
        assertNull(follow.projection)
    }

    @Test fun advancingOldAudioCannotPullTheReaderBackWhileTheNextChapterLoads() = runTest {
        val follow = NarrationFollow(2)
        follow.clip({ clip(2) }) { error("Already visible") }
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        val earlier = launch(start = CoroutineStart.UNDISPATCHED) { follow.readerMoved(3) { first.await() } }
        val latest = launch(start = CoroutineStart.UNDISPATCHED) { follow.readerMoved(5) { second.await() } }
        first.complete(Unit)
        earlier.join()
        follow.clip({ error("Still seeking") }) { error("Stale chapter") }
        assertNull(follow.projection)
        second.complete(Unit)
        latest.join()
        follow.clip({ clip(5) }) { error("Already visible") }
        assertEquals(clip(5), follow.projection)
    }

    @Test fun cancelledLookupCannotReplaceTheNextClip() = runTest {
        val follow = NarrationFollow(2)
        val gate = CompletableDeferred<Unit>()
        val pending = launch(start = CoroutineStart.UNDISPATCHED) {
            follow.clip({ withContext(NonCancellable) { gate.await() }; clip(3) }) { error("Stale clip") }
        }
        pending.cancel()
        follow.clip({ clip(2) }) { error("Should stay put") }
        gate.complete(Unit)
        pending.join()
        assertEquals(clip(2), follow.projection)
    }

    @Test fun seekingUsesOnlyAnOffsetFromTheRequestedChapter() {
        assertNull(Locator(3, 2, 12).narrationOffset(7))
        assertNull(Locator(3, 2, -1).narrationOffset(3))
        assertEquals(12, Locator(3, 2, 12).narrationOffset(3))
    }

    @Test fun stoppedAndReplacedPlansCannotReuseAnOldClipButAnIdenticalRestartProjectsAgain() {
        val state = SharedMediaOverlayPlaybackState(spineItemIndex = 7, clipIndex = 2)
        val original = state.readerClip(10L, 7)
        assertEquals(NarrationClip(10L, 7, 2), original)
        assertNull(state.readerClip(10L, null))
        assertNull(state.readerClip(10L, 8))
        assertNull(state.copy(spineItemIndex = null).readerClip(10L, 7))
        assertEquals(original, state.copy(positionMs = 500).readerClip(10L, 7))
        assertFalse(original == state.readerClip(11L, 7))
        assertEquals(NarrationClip(10L, 8, 0), state.copy(spineItemIndex = 8, clipIndex = 0).readerClip(10L, 8))
    }

    @Test fun clockUpdatesDoNotInvalidateReaderControls() {
        val state = SharedMediaOverlayPlaybackState(spineItemIndex = 1)
        assertTrue(sameReaderNarration(state, state.copy(positionMs = 321)))
        for (change in listOf(
            state.copy(spineItemIndex = null), state.copy(spineItemIndex = 2), state.copy(clipIndex = 1),
            state.copy(isPlaying = true), state.copy(isLoading = true), state.copy(speed = 1.5f),
            state.copy(narrator = "A"),
        )) assertFalse(sameReaderNarration(state, change))
    }
}

package io.github.fpqc.doxa

import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderScanFeedbackTest {
    private val state = MutableStateFlow(ReaderScreenState())
    private val feedback = FolderScanFeedback(state)
    private val a = UUID(0L, 1L)
    private val b = UUID(0L, 2L)

    @Test fun replacingWorkCancelsOnlyTheObserverAndIgnoresEveryLateEvent() {
        feedback.replace(a, true, "refused") { true }
        val first = Job()
        assertTrue(feedback.observe(a, first))
        feedback.running(a, "first")
        feedback.replace(b, true, "refused") { true }
        assertTrue(first.isCancelled)
        feedback.running(b, "second")
        val active = state.value
        assertTrue(active.isRefreshing)
        assertEquals("second", active.bannerMessage?.message)
        feedback.failed(a, "cancelled")
        feedback.succeeded(a, emptyList(), 5L, "stale")
        feedback.running(a, "old")
        assertSame(active, state.value)
        feedback.succeeded(b, emptyList(), 9L, "done")
        assertFalse(state.value.isRefreshing)
        assertEquals("done", state.value.bannerMessage?.message)
        assertEquals(9L, state.value.lastFolderScanTime)
        feedback.failed(b, "duplicate")
        assertNull(state.value.errorMessage)
    }

    @Test fun delayedStartupObserverCannotClaimTheNextRequest() {
        feedback.replace(a, false, "refused") { true }
        feedback.replace(b, true, "refused") { true }
        val late = Job()
        assertFalse(feedback.observe(a, late))
        late.cancel()
        feedback.running(b, "loading")
        feedback.failed(b, "failed")
        assertFalse(state.value.isRefreshing)
        assertEquals("failed", state.value.errorMessage)
        assertNull(state.value.bannerMessage)
    }

    @Test fun refusedReplacementKeepsThePreviousObserverAndItsCompletion() {
        feedback.replace(a, true, "refused") { true }
        val observer = Job()
        assertTrue(feedback.observe(a, observer))
        feedback.running(a, "working")
        val progress = state.value
        assertFalse(feedback.replace(b, false, "refused") { false })
        assertSame(progress, state.value)
        assertFalse(feedback.replace(b, true, "refused") { false })
        assertEquals("refused", state.value.errorMessage)
        assertTrue(observer.isActive)
        assertTrue(state.value.isRefreshing)
        assertEquals("working", state.value.bannerMessage?.message)
        feedback.succeeded(a, emptyList(), 42L, "finished")
        assertEquals(42L, state.value.lastFolderScanTime)
        assertEquals("finished", state.value.bannerMessage?.message)
        assertFalse(state.value.isRefreshing)
        observer.complete()
    }

    @Test fun refusedManualRefreshWithoutVisibleWorkReleasesTheSpinner() {
        state.value = state.value.copy(isRefreshing = true)
        assertFalse(feedback.replace(a, true, "refused") { false })
        assertEquals("refused", state.value.errorMessage)
        assertFalse(state.value.isRefreshing)
    }

    @Test fun acceptedSilentReplacementFinishesVisibleFeedbackIfObservationFails() {
        feedback.replace(a, true, "refused") { true }
        feedback.running(a, "working")
        assertTrue(feedback.replace(b, false, "refused") { true })
        feedback.failed(b, "unavailable")
        assertFalse(state.value.isRefreshing)
        assertEquals("unavailable", state.value.errorMessage)
        assertNull(state.value.bannerMessage)
    }

    @Test fun silentWorkAfterCompletionPreservesUnrelatedBanner() {
        feedback.replace(a, true, "refused") { true }
        feedback.succeeded(a, emptyList(), 10L, "done")
        state.value = state.value.copy(bannerDelivery = BannerDelivery("other"))
        val unrelated = state.value
        feedback.replace(b, false, "refused") { true }
        feedback.running(b, "silent")
        feedback.failed(b, "silent")
        assertSame(unrelated, state.value)
    }
}

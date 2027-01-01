package io.github.fpqc.doxa

import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BannerDeliveryTest {
    private val state = MutableStateFlow(ReaderScreenState())

    private fun post(message: String): BannerDelivery {
        val delivery = BannerDelivery(message)
        state.value = state.value.copy(bannerDelivery = delivery)
        return delivery
    }

    @Test fun repeatedTextGetsAnotherFullTimeoutButUnrelatedStateDoesNot() = runTest {
        backgroundScope.launch { state.expireBanners() }
        post("same")
        runCurrent()
        advanceTimeBy(2_999)
        val second = post("same")
        runCurrent()
        advanceTimeBy(1)
        runCurrent()
        assertSame(second, state.value.bannerDelivery)
        state.value = state.value.copy(isLoading = true)
        runCurrent()
        advanceTimeBy(2_998)
        runCurrent()
        assertEquals("same", state.value.bannerMessage?.message)
        advanceTimeBy(1)
        runCurrent()
        assertNull(state.value.bannerMessage)
        assertTrue(state.value.isLoading)
    }

    @Test fun oldCompletionCannotClearAnIdenticalReplacementBeforeObservation() {
        val old = post("A")
        post("B")
        val new = post("A")
        val latest = state.value
        assertSame(latest, latest.expireBanner(old))
        assertNull(latest.expireBanner(new).bannerMessage)
    }

    @Test fun scanProgressPersistsAndCompletionExpiresWithoutChangingScanState() = runTest {
        backgroundScope.launch { state.expireBanners() }
        post("other")
        runCurrent()
        val scan = FolderScanFeedback(state)
        val id = UUID(0L, 1L)
        scan.replace(id, true, "failed") { true }
        scan.running(id, "working")
        runCurrent()
        advanceTimeBy(6_000)
        runCurrent()
        assertTrue(state.value.isRefreshing)
        assertEquals("working", state.value.bannerMessage?.message)
        val active = state.value
        scan.running(id, "working")
        assertSame(active, state.value)
        scan.succeeded(id, emptyList(), 42L, "done")
        runCurrent()
        assertEquals("done", state.value.bannerMessage?.message)
        advanceTimeBy(3_000)
        runCurrent()
        assertNull(state.value.bannerMessage)
        assertEquals(42L, state.value.lastFolderScanTime)
    }

    @Test fun explicitClearAndScopeCancellationRetireTheTimer() = runTest {
        val observer = backgroundScope.launch { state.expireBanners() }
        post("first")
        runCurrent()
        advanceTimeBy(1_000)
        state.value = state.value.copy(bannerDelivery = null)
        runCurrent()
        assertNull(state.value.bannerMessage)
        val next = post("first")
        runCurrent()
        advanceTimeBy(2_000)
        runCurrent()
        assertSame(next, state.value.bannerDelivery)
        observer.cancel()
        advanceTimeBy(5_000)
        runCurrent()
        assertSame(next, state.value.bannerDelivery)
    }
}

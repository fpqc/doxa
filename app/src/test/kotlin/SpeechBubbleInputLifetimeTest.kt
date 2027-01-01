package io.github.fpqc.doxa

import android.graphics.Bitmap
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechBubbleInputLifetimeTest {
    private fun input() = mockk<Bitmap> {
        every { width } returns 10
        every { height } returns 10
    }

    @Test fun onlyTheSupplyingCallerKeepsItsImageUntilDetectionFinishes() = runTest {
        val cache = SpeechBubbleCache(this, StandardTestDispatcher(testScheduler))
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val bitmap = input()
        val supplier = async {
            cache.get("comic", 1, bitmap) {
                started.complete(Unit)
                release.await()
                emptyList()
            }
        }
        started.await()
        val other = input()
        val waiter = async { cache.get("comic", 1, other) { error("duplicate detection") } }
        testScheduler.runCurrent()
        waiter.cancel()
        supplier.cancel()
        testScheduler.runCurrent()
        try {
            assertTrue(waiter.isCompleted)
            assertFalse(supplier.isCompleted)
        } finally {
            release.complete(Unit)
            supplier.join()
        }
        assertTrue(cache.hasCachedSpeechBubbles("comic", 1))
    }

    @Test fun clearingCacheStillWaitsForRunningDetectorCleanup() = runTest {
        val cache = SpeechBubbleCache(this, StandardTestDispatcher(testScheduler))
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val bitmap = input()
        val supplier = async {
            cache.get("comic", 1, bitmap) {
                started.complete(Unit)
                // Model a native call which cannot be stopped by cancellation.
                withContext(NonCancellable) { release.await() }
                emptyList()
            }
        }
        started.await()
        supplier.cancel()
        cache.clear()
        testScheduler.runCurrent()
        try {
            assertFalse(supplier.isCompleted)
        } finally {
            release.complete(Unit)
            supplier.join()
        }
        assertTrue(supplier.isCancelled)
        assertFalse(cache.hasCachedSpeechBubbles("comic", 1))
    }

    @Test fun clearBetweenDetectionAndPublicationCannotSeedTheReplacement() = runTest {
        val cache = SpeechBubbleCache(this, StandardTestDispatcher(testScheduler))
        val source = input()
        // Width is read while normalizing, after detection has checked cancellation.
        every { source.width } answers {
            cache.clear()
            10
        }
        val first = async { cache.get("comic", 1, source) { emptyList() } }
        first.join()
        assertTrue(first.isCancelled)
        assertFalse(cache.hasCachedSpeechBubbles("comic", 1))

        var ran = false
        cache.get("comic", 1, input()) {
            ran = true
            emptyList()
        }
        assertTrue(ran)
        assertTrue(cache.hasCachedSpeechBubbles("comic", 1))
    }

    @Test fun oldSupplierCannotUnregisterAnInFlightReplacement() = runTest {
        val cache = SpeechBubbleCache(this, StandardTestDispatcher(testScheduler))
        val old = CompletableDeferred<Unit>()
        val replacement = CompletableDeferred<Unit>()
        val first = async {
            cache.get("comic", 1, input()) {
                withContext(NonCancellable) { old.await() }
                emptyList()
            }
        }
        testScheduler.runCurrent()
        cache.clear()
        val next = async {
            cache.get("comic", 1, input()) {
                replacement.await()
                emptyList()
            }
        }
        testScheduler.runCurrent()
        old.complete(Unit)
        first.join()
        val waiter = async { cache.get("comic", 1, input()) { error("lost replacement") } }
        testScheduler.runCurrent()
        try {
            assertTrue(first.isCancelled)
            assertFalse(cache.hasCachedSpeechBubbles("comic", 1))
            assertFalse(waiter.isCompleted)
        } finally {
            replacement.complete(Unit)
        }
        next.await()
        waiter.await()
        assertTrue(cache.hasCachedSpeechBubbles("comic", 1))
    }
}

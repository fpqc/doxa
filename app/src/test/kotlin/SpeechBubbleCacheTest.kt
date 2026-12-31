package io.github.fpqc.doxa

import android.graphics.Bitmap
import android.graphics.RectF
import io.github.fpqc.doxa.ml.SpeechBubble
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SpeechBubbleCacheTest {
    @Test fun concurrentRequestsShareDetectionAndRescaleWithoutChangingTheMask() = runTest {
        val cache = SpeechBubbleCache(this, StandardTestDispatcher(testScheduler))
        val small = Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888)
        val large = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val mask = Bitmap.createBitmap(5, 5, Bitmap.Config.ALPHA_8)
        val release = CompletableDeferred<Unit>()
        val first = async {
            cache.get("comic", 2, small) {
                release.await()
                listOf(SpeechBubble(RectF(25f, 0f, 75f, 25f), mask), SpeechBubble(RectF()))
            }
        }
        testScheduler.runCurrent()
        val second = async { cache.get("comic", 2, large) { error("duplicate detection") } }
        testScheduler.runCurrent()
        assertFalse(second.isCompleted)
        release.complete(Unit)
        assertEquals(RectF(25f, 0f, 75f, 25f), first.await().single().bounds)
        val scaled = second.await().single()
        assertEquals(RectF(50f, 0f, 150f, 100f), scaled.bounds)
        assertSame(mask, scaled.maskBitmap)
        assertEquals(scaled, cache.get("comic", 2, large) { error("miss") }.single())
        assertFalse(cache.hasCachedSpeechBubbles("other", 2))
        assertFalse(cache.hasCachedSpeechBubbles("comic", 3))
        cache.clear()
        assertFalse(cache.hasCachedSpeechBubbles("comic", 2))
    }
}

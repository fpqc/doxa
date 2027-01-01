package io.github.fpqc.doxa.pdf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import io.github.fpqc.doxa.shared.pdf.launchSharedPdfDockGlide
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfDockMotionTest {
    @Test fun redirectStartsAtTheVisiblePositionAndOnlyTheLastTargetWins() = runTest {
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(coroutineContext + clock)
        val glide = Animatable(Offset.Zero, Offset.VectorConverter)
        var offset = Offset.Zero
        fun settle(target: Offset) {
            launchSharedPdfDockGlide(scope, glide, offset, target, { offset = it })
            testScheduler.runCurrent()
        }
        fun frame(ms: Long) {
            clock.sendFrame(ms * 1_000_000)
            testScheduler.runCurrent()
        }

        settle(Offset(0f, 500f))
        frame(1)
        frame(151)
        val moving = offset + glide.value
        assertTrue(moving.y > 0f && moving.y < 500f)
        settle(Offset(0f, 100f))
        assertEquals(moving.y, (offset + glide.value).y, .01f)
        frame(170)
        frame(490)
        assertEquals(Offset(0f, 100f), offset)
        assertEquals(Offset.Zero, glide.value)
    }
}

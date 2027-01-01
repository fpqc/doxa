package io.github.fpqc.doxa.pdf

import androidx.compose.ui.MotionDurationScale
import io.github.fpqc.doxa.shared.ui.ScrollPhysicsMotionDurationScale
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PdfSpreadMotionTest {
    @Test fun newGestureCancelsBothAxesAndQuickZoomWithoutAnOldJobClearingTheNewOne() = runTest {
        val motion = PdfSpreadMotion(this)
        val writes = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        motion.fling {
            for (axis in listOf("x", "y")) launch {
                writes += "start $axis"
                release.await()
                writes += axis
            }
        }
        runCurrent()
        motion.zoom {
            writes += "start zoom"
            release.await()
            writes += "zoom"
        }
        runCurrent()
        motion.stop()
        release.complete(Unit)
        runCurrent()
        assertEquals(listOf("start x", "start y", "start zoom"), writes)
    }

    @Test fun retiringTheSpreadCancelsItsResetWithoutCancelingTheNewSpread() = runTest {
        val old = CoroutineScope(coroutineContext + Job(coroutineContext.job))
        val completion = CompletableDeferred<Unit>()
        val writes = mutableListOf<Int>()
        PdfSpreadMotion(old).zoom { completion.await(); writes += 1 }
        runCurrent()
        old.cancel()
        PdfSpreadMotion(this).fling { completion.await(); writes += 2 }
        completion.complete(Unit)
        runCurrent()
        assertEquals(listOf(2), writes)
    }

    @Test fun onlyFingerFlingOverridesReducedMotion() = runTest {
        val reduced = object : MotionDurationScale { override val scaleFactor = 0f }
        val motion = PdfSpreadMotion(CoroutineScope(coroutineContext + reduced))
        val scales = mutableListOf<MotionDurationScale?>()
        motion.zoom { scales += coroutineContext[MotionDurationScale] }
        runCurrent()
        motion.fling { scales += coroutineContext[MotionDurationScale] }
        runCurrent()
        assertEquals(listOf(reduced, ScrollPhysicsMotionDurationScale), scales)
    }
}

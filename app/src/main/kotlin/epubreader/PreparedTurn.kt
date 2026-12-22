package io.github.fpqc.doxa.epubreader

import android.animation.ValueAnimator
import android.os.Build
import android.view.Choreographer
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlinx.coroutines.suspendCancellableCoroutine

/** Process lifetime only. The library and reader have separate compositions. */
internal object ReaderExperiments {
    var preparedTurns by mutableStateOf(false)
}

/** The pager already places both adjacent pages. Keep their physical slots fixed until commit. */
internal class PreparedTurn(private val pager: PagerState) {
    var displacement by mutableFloatStateOf(0f)
        private set

    suspend fun tryTurn(target: Int, durationMs: Int): Boolean {
        if (!ReaderExperiments.preparedTurns || Build.VERSION.SDK_INT < 33 ||
            pager.isScrollInProgress || pager.currentPageOffsetFraction != 0f ||
            abs(target - pager.currentPage) != 1 || target !in 0 until pager.pageCount ||
            pager.layoutInfo.beyondViewportPageCount < 1 || pager.layoutInfo.pageSize <= 0
        ) return false
        val scale = ValueAnimator.getDurationScale()
        if (scale <= 0f) return false
        animate(target, durationMs * scale)
        return true
    }

    @RequiresApi(33)
    private suspend fun animate(target: Int, durationMs: Float) = with(pager) {
        val start = System.nanoTime()
        val clock = Choreographer.getInstance()
        // Participate in pager mutation so a drag or another scroll cancels the turn.
        pager.scroll {
            val origin = pager.currentPage
            val direction = target - origin
            updateTargetPage(target)
            try {
                var progress = 0f
                while (true) {
                    val expected = suspendCancellableCoroutine<Long> { continuation ->
                        val tick = Choreographer.VsyncCallback { frame ->
                            continuation.resumeWith(Result.success(frame.preferredFrameTimeline.expectedPresentationTimeNanos))
                        }
                        continuation.invokeOnCancellation { clock.removeVsyncCallback(tick) }
                        clock.postVsyncCallback(tick)
                    }
                    if (pager.currentPage != origin || target !in 0 until pager.pageCount) return@scroll
                    progress = ((expected - start) / (durationMs * 1e6f)).coerceIn(progress, 1f)
                    if (progress == 1f) break
                    // Easing can round to 1 before the final tick. The outgoing leaf at
                    // offset -1 still occupies the center slot until the pager commits.
                    val eased = FastOutSlowInEasing.transform(progress)
                    if (eased >= 1f) break
                    displacement = direction * eased
                }
                displacement = 0f
                updateCurrentPage(target)
            } finally {
                displacement = 0f
            }
        }
    }
}

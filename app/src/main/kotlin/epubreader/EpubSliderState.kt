package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.shared.ReaderLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Reader-scoped. The slider widget owns its live thumb and never writes it back as a committed page. */
internal class EpubSliderState {
    var currentPage by mutableFloatStateOf(0f)
    var isScrubbing by mutableStateOf(false)
        private set

    private var pending: Job? = null
    private var origin: ReaderLocator? = null

    fun syncPage(currentStep: Int, jumpTargetSpread: Int?) {
        if (isScrubbing) return
        currentPage = (jumpTargetSpread?.plus(1) ?: currentStep).toFloat()
    }

    var followingPreview by mutableStateOf(false)
        private set

    // Down alone can be a tap. Keep the animated route's neighbours until a distinct step arrives.
    fun beginPreview(moved: Boolean = false) {
        if (moved) followingPreview = true
        isScrubbing = true
    }

    // Lifting a finger hides the preview. Only a new destination supersedes a delayed jump.
    fun finishScrub() {
        followingPreview = false
        isScrubbing = false
    }

    fun cancelPendingJump() {
        pending?.cancel()
        pending = null
        origin = null
    }

    fun scrub(
        scope: CoroutineScope,
        page: Int,
        captureOrigin: () -> ReaderLocator?,
        jump: (Int, ReaderLocator?) -> Unit,
    ) {
        isScrubbing = true
        val start = origin ?: captureOrigin()
        origin = start
        pending?.cancel()
        pending = scope.launch {
            delay(200)
            // All requests run on the reader's UI scope. Clear only after the cancellable delay,
            // so cleanup from an older job cannot discard its replacement's origin.
            pending = null
            origin = null
            jump(page, start)
            finishScrub()
        }
    }
}

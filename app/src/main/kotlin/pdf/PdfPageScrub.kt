package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.shared.pdf.PdfNavigationReason
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Pane-local slider preview. Only the pending scrub can commit delayed navigation. */
internal class PdfPageScrub {
    var page by mutableFloatStateOf(0f)
        private set
    var previewing by mutableStateOf(false)
        private set
    private var pending: Job? = null

    fun sync(position: Float) {
        page = position
    }

    fun cancel() {
        pending?.cancel()
        pending = null
        previewing = false
    }

    fun jump(index: Int, maxPage: Int, navigate: (Int, PdfNavigationReason) -> Unit) {
        cancel()
        val target = index.coerceIn(0, maxPage)
        page = target.toFloat()
        navigate(target, PdfNavigationReason.PAGE_SLIDER)
    }

    fun scrub(
        position: Float,
        maxPage: Int,
        scope: CoroutineScope,
        navigate: (Int, PdfNavigationReason) -> Unit,
    ) {
        if (!scope.isActive) return
        pending?.cancel()
        page = position.coerceIn(0f, maxPage.toFloat())
        previewing = true
        pending = scope.launch {
            try {
                delay(200)
                val target = position.roundToInt().coerceIn(0, maxPage)
                navigate(target, PdfNavigationReason.PAGE_SLIDER)
                if (pending === coroutineContext[Job]) page = target.toFloat()
            } finally {
                if (pending === coroutineContext[Job]) {
                    pending = null
                    previewing = false
                }
            }
        }
    }
}

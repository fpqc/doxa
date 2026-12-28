package io.github.fpqc.doxa.epubreader

import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.foundation.pager.PagerState
import io.github.fpqc.doxa.shared.ui.PageTurnStyle
import kotlin.math.abs

/** Fresh Fast processes only. No stored preferences or book identifiers. */
internal object TurnTrial {
    var enabled = false
        private set
    var hintOnDown = true
        private set

    fun configure(mode: String?) {
        if (mode !in setOf("up", "both", "retained")) return
        enabled = true
        hintOnDown = mode != "up"
        ReaderExperiments.composeContent = mode == "retained"
        ReaderExperiments.pager.select(PageTurnStyle.PLAY_BOOKS)
        Log.i("DoxaTurnTrial", "mode=$mode")
    }

    // Sample both pagers at the same point in traversal. Join sample times to
    // framestats on the host. Progress is logical page travel, not curl-tip x.
    fun measure(view: View, pager: PagerState, jump: PaginatedJump, target: Int, up: Long, down: Boolean) {
        val command = System.nanoTime()
        val origin = pager.currentPage
        if (abs(target - origin) != 1) return
        val motion = jump.motion
        val observer = view.viewTreeObserver
        val sample = object : ViewTreeObserver.OnDrawListener {
            var first = 0L
            var tenth = 0L
            var full = 0L

            override fun onDraw() {
                if (full != 0L) return
                val offset = if (motion == null) {
                    (pager.currentPage - origin) + pager.currentPageOffsetFraction
                } else if (pager.currentPage == target) {
                    (target - origin).toFloat()
                } else -motion.pageOffset(origin)
                val progress = offset * (target - origin)
                val now = System.nanoTime()
                if (first == 0L && progress >= .5f / view.width) first = now
                if (tenth == 0L && progress >= 100f / view.width) tenth = now
                if (progress >= 1f - .5f / view.width) full = now
            }
        }
        observer.addOnDrawListener(sample)
        view.postDelayed({
            if (observer.isAlive) observer.removeOnDrawListener(sample)
            Log.i("DoxaTurnTrial", "retained=${motion != null} down=$down up=$up command=$command " +
                "first=${sample.first} hundred=${sample.tenth} full=${sample.full} settled=${pager.settledPage == target}")
        }, 650)
    }
}

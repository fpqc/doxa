package lab.turn

import android.view.Choreographer
import android.view.View
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import kotlin.math.*

// Main thread only. Coordinates are in pages. Only slot identity is observable
// in composition. A turn never writes the state of an already resident child.
internal class RetainedPager(
    private val view: View, private val count: Int, initial: Int,
    private val event: (String, Long) -> Unit,
    private val finished: (Int) -> Unit
) {
    init { require(initial in 0 until count) }
    private val clock = Choreographer.getInstance()
    private inner class Slot(index: Int) {
        var page by mutableIntStateOf(index)
        var placed = -1
        var node: Layer? = null
    }
    private val slots = List(4) {
        Slot((initial + it - 1).takeIf { p -> it < 3 && p in 0 until count } ?: -1)
    }
    var position = initial.toFloat()
        private set
    var target = initial
        private set
    private var from = position
    private var start = 0L
    private var duration = 0L
    private var moving = false
    private var ticks = 0
    private var pending = false
    private var waiting = false
    private var generation = 0
    private var planned = -1
    private val replenish = object : Runnable {
        override fun run() {
            if (!moving && planned >= 0) {
                bind(planned)
                planned = missing()
                if (planned >= 0) view.postDelayed(this, 24)
            }
        }
    }

    private fun missing(): Int = (target - 1..target + 1).firstOrNull { p ->
        p in 0 until count && slots.none { it.page == p }
    } ?: -1

    private inner class Layer(val slot: Slot) : Modifier.Node(), DrawModifierNode {
        override fun onAttach() { slot.node = this }
        override fun onDetach() { slot.node = null }
        override fun ContentDrawScope.draw() {
            val page = slot.page
            if (page < 0) return
            val x = ((page - position).coerceIn(-1f, 1f) * size.width).roundToInt()
            // The outer clip hides neighbors. Record their inner layers too.
            translate(left = x.toFloat()) { this@draw.drawContent() }
            if (abs(x) < size.width) event("visible", (page.toLong() shl 32) or (x.toLong() and 0xffffffffL))
        }
    }
    private inner class Element(val slot: Slot) : ModifierNodeElement<Layer>() {
        override fun create() = Layer(slot)
        override fun update(node: Layer) = Unit
        override fun equals(other: Any?) = other is Element && other.slot === slot
        override fun hashCode() = slot.hashCode()
    }

    @Composable
    fun Render(modifier: Modifier, content: @Composable (Int) -> Unit) {
        Box(modifier.clipToBounds()) {
            for (slot in slots) Page(slot, content)
        }
        DisposableEffect(this) { onDispose { cancel() } }
    }

    @Composable
    private fun Page(slot: Slot, content: @Composable (Int) -> Unit) {
        val page = slot.page
        Box(Modifier.fillMaxSize().then(Element(slot)).graphicsLayer {}) {
            if (page >= 0) key(page) {
                Box(Modifier.fillMaxSize().onPlaced {
                    if (slot.placed != page) {
                        slot.placed = page
                        event("resident", page.toLong())
                        if (waiting && target == page) schedule()
                    }
                }) { content(page) }
            }
        }
    }

    private fun show(next: Float) {
        val old = position
        position = next
        for (slot in slots) {
            if (abs(slot.page - old) < 1f || abs(slot.page - next) < 1f)
                slot.node?.invalidateDraw()
        }
    }

    // Keep both pages of an interrupted transition. Prefer an empty slot,
    // otherwise evict the most distant page outside the requested neighborhood.
    private fun bind(page: Int) {
        val victim = slots.filter { it.page < 0 || (abs(it.page - position) >= 1f && it.page != target) }
            .maxBy { if (it.page < 0) Int.MAX_VALUE else abs(it.page - target) }
        event("bind", page.toLong())
        victim.page = page
    }

    fun navigate(index: Int, ms: Int, now: Long) {
        require(ms >= 0)
        generation++
        view.removeCallbacks(replenish)
        target = index.coerceIn(0, count - 1)
        from = position
        val distance = abs(target - from)
        duration = if (distance <= 1f) (ms * 1e6 * distance).toLong() else 0L
        start = now
        ticks = 0
        moving = true
        planned = -1
        waiting = slots.none { it.placed == target && it.page == target }
        if (waiting) {
            event("miss", target.toLong())
        } else {
            planned = missing()
            if (duration == 0L) settle()
        }
        if (moving) schedule()
    }

    private fun settle() {
        show(target.toFloat())
        moving = false
        if (planned >= 0) {
            // Start only after submission of the destination frame. A generation
            // check also rejects callbacks from a superseded jump or reversal.
            val request = generation
            view.viewTreeObserver.registerFrameCommitCallback {
                if (request == generation) view.postDelayed(replenish, 32)
            }
        }
        finished(target)
    }

    private fun schedule() {
        if (!pending) {
            pending = true
            clock.postVsyncCallback(callback)
        }
    }

    private val callback = Choreographer.VsyncCallback { data ->
        pending = false
        if (waiting) {
            // Coalesce same-loop misses before allocating any slot.
            if (slots.none { it.placed == target && it.page == target }) {
                if (slots.none { it.page == target }) bind(target)
                return@VsyncCallback
            }
            planned = missing()
            waiting = false
            start = System.nanoTime()
        }
        val frame = data.preferredFrameTimeline
        ticks++
        if (moving) {
            val t = if (duration == 0L) 1f else
                ((frame.expectedPresentationTimeNanos - start).toFloat() / duration).coerceIn(0f, 1f)
            if (t >= 1f) settle()
            else show(from + (target - from) * FastOutSlowInEasing.transform(t))
        }
        // Use one mid-turn opportunity per missing neighbor. A snapshot write
        // schedules separate composition and layout work on the following frame.
        if (moving && planned >= 0 && ticks >= 6 &&
            frame.deadlineNanos - System.nanoTime() > 4_000_000L) {
            bind(planned)
            planned = missing()
        }
        if (moving) schedule()
    }

    fun cancel() {
        generation++
        view.removeCallbacks(replenish)
        clock.removeVsyncCallback(callback)
        pending = false
        moving = false
        waiting = false
    }
}

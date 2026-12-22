package lab.turn

import android.annotation.TargetApi
import android.graphics.HardwareBufferRenderer
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.view.Choreographer
import android.view.SurfaceControl
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import java.time.Duration
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** A bounded, immutable edition. Stage with Compose, then discard every staging tree.
 * Full window only. No page ever receives input or changes while resident. */
@TargetApi(36)
internal class ResidentViewport(
    private val host: ComponentActivity,
    pageCount: Int,
    content: @Composable (Int) -> Unit,
) : AutoCloseable {
    private val root = FrameLayout(host)
    private val strip = SurfaceControl.Builder().setName("ResidentStrip").build()
    private val transaction = SurfaceControl.Transaction()
    private val fenceReader = Executors.newSingleThreadExecutor()
    private var closed = false
    private var pending = pageCount
    private var width = 0
    private var height = 0

    private inner class Page(val index: Int) {
        val surface = SurfaceControl.Builder().setName("ResidentPage$index")
            .setOpaque(true).setParent(strip).build()
        var buffer: HardwareBuffer? = null

        fun record(view: ComposeView) {
            check(view.width == width && view.height == height)
            val node = RenderNode("Prepared$index")
            node.setPosition(0, 0, width, height)
            val canvas = node.beginRecording()
            try { view.draw(canvas) } finally { node.endRecording() }
            val pixels = HardwareBuffer.create(width, height, HardwareBuffer.RGBA_8888, 1,
                HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or
                    HardwareBuffer.USAGE_COMPOSER_OVERLAY)
            val renderer = HardwareBufferRenderer(pixels)
            renderer.setContentRoot(node)
            renderer.obtainRenderRequest().draw(fenceReader) { result ->
                val complete = result.fence.use { !it.isValid || it.await(Duration.ofSeconds(2)) }
                host.mainExecutor.execute {
                    // Never race native draw() returning on the submitting thread.
                    renderer.close()
                    pending--
                    if (closed && pending == 0) fenceReader.shutdown()
                    if (closed) pixels.close() else {
                        check(complete && result.status == 0)
                        buffer = pixels
                        if (pending == 0) publish()
                    }
                }
            }
        }
    }

    private val pages = List(pageCount) { Page(it) }

    init {
        host.setContentView(root)
        pages.forEach { page ->
            val child = ComposeView(host)
            child.setContent { content(page.index) }
            root.addView(child, -1, -1)
        }
        root.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                root.post {
                    if (!closed) {
                        width = root.width
                        height = root.height
                        pages.forEach { it.record(root.getChildAt(it.index) as ComposeView) }
                    }
                }
                return true
            }
        })
    }

    private fun publish() {
        checkNotNull(root.rootSurfaceControl?.buildReparentTransaction(strip)).use { tx ->
            pages.forEach {
                tx.setBuffer(it.surface, checkNotNull(it.buffer))
                    .setPosition(it.surface, (it.index * width).toFloat(), 0f)
                    .setVisibility(it.surface, true)
            }
            tx.setLayer(strip, 1).setVisibility(strip, true).apply()
        }
        root.removeAllViews()
    }

    // The normal path submits only the strip transform. A separate instrumented
    // arm reasserts a resident buffer to make the commit visible in FrameTimeline.
    fun move(x: Int, stamp: Boolean) {
        check(!closed && pending == 0 && x in 0..pages.lastIndex * width)
        transaction.setPosition(strip, -x.toFloat(), 0f)
        if (stamp) {
            val page = pages[x / width]
            transaction.setBuffer(page.surface, checkNotNull(page.buffer))
        }
        transaction.apply()
    }

    override fun close() {
        if (closed) return
        closed = true
        transaction.reparent(strip, null).apply()
        transaction.close()
        pages.forEach { it.surface.release(); it.buffer?.close() }
        strip.release()
        if (pending == 0 || width == 0) fenceReader.shutdown()
    }
}

/** Identical command clock for the Android View and compositor controls.
 * Sample at vsync time. Neither arm receives a head start from a predicted future time. */
internal class TurnClock {
    private val clock = Choreographer.getInstance()
    private var callback: Choreographer.FrameCallback? = null

    fun run(duration: Int, start: Long, width: Int, move: (Int) -> Unit, finish: () -> Unit) {
        check(callback == null)
        if (duration == 0) {
            move(width)
            finish()
            return
        }
        callback = object : Choreographer.FrameCallback {
            var previous = 0
            override fun doFrame(time: Long) {
                val fraction = ((time - start) / (duration * 1e6f)).coerceIn(0f, 1f)
                val x = (width * FastOutSlowInEasing.transform(fraction)).roundToInt()
                if (x > previous) move(x)
                previous = x
                if (x == width) {
                    callback = null
                    finish()
                } else clock.postFrameCallback(this)
            }
        }.also { clock.postFrameCallback(it) }
    }

    fun cancel() {
        callback?.let(clock::removeFrameCallback)
        callback = null
    }
}

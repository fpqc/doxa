package lab.turn

import android.annotation.TargetApi
import android.graphics.HardwareBufferRenderer
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.view.SurfaceControl
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import java.time.Duration

// Two immutable full-size Compose images isolate presentation from preparation.
// Never draw into a buffer after submitting it to the compositor.
@TargetApi(35)
internal class SheetSurface(private val host: ComponentActivity, colors: IntArray) {
    private val parent = FrameLayout(host)
    private val layer = SurfaceControl.Builder().setName("TurnLabSheet").setOpaque(true).build()
    private val buffers = arrayOfNulls<HardwareBuffer>(2)
    private var closed = false
    private var ready = 0

    init {
        host.setContentView(parent)
        val pages = colors.map { color ->
            ComposeView(host).apply {
                setContent { Box(Modifier.fillMaxSize().background(Color(color))) }
                this@SheetSurface.parent.addView(this, -1, -1)
            }
        }
        parent.postDelayed({
            if (!closed) {
                checkNotNull(parent.rootSurfaceControl?.buildReparentTransaction(layer)).use {
                    it.setLayer(layer, 1).apply()
                }
                pages.forEachIndexed { i, view ->
                    val node = RenderNode("Sheet$i")
                    node.setPosition(0, 0, view.width, view.height)
                    view.draw(node.beginRecording())
                    node.endRecording()
                    val b = HardwareBuffer.create(view.width, view.height, HardwareBuffer.RGBA_8888, 1,
                        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or
                            HardwareBuffer.USAGE_COMPOSER_OVERLAY)
                    buffers[i] = b
                    val renderer = HardwareBufferRenderer(b)
                    renderer.setContentRoot(node)
                    renderer.obtainRenderRequest().draw(host.mainExecutor) { result ->
                        result.fence.use { check(!it.isValid || it.await(Duration.ofSeconds(1))) }
                        renderer.close()
                        check(result.status == 0)
                        if (!closed && ++ready == 2) present(0, null)
                    }
                }
            }
        }, 450)
    }

    fun present(index: Int, token: Long?) {
        check(ready == 2 && !closed)
        SurfaceControl.Transaction().use { tx ->
            if (token != null) tx.setFrameTimeline(token)
            tx.setBuffer(layer, checkNotNull(buffers[index])).setVisibility(layer, true).apply()
        }
    }

    fun close() {
        closed = true
        SurfaceControl.Transaction().use { it.reparent(layer, null).apply() }
        layer.release()
        buffers.forEach { it?.close() }
    }
}

package io.github.fpqc.doxa.paginatedreader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RenderNode
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.fpqc.composecontent.Transition
import io.github.fpqc.composecontent.TurnFrame
import io.github.fpqc.doxa.shared.ui.RollingCurlEffect

/** Match the ordinary pager's logical z-order. The lower numbered page is always on top. */
@RequiresApi(35)
internal class ResidentCurl(private val spread: Boolean, paper: Color) : Transition.Shader {
    private val dark = paper.luminance() < 0.5f
    private var previous: TurnFrame? = null
    private var lower: RollingCurlEffect? = null
    private var upper: RollingCurlEffect? = null

    override fun draw(canvas: Canvas, outgoing: Bitmap, incoming: Bitmap, frame: TurnFrame) {
        val before = previous
        if (before == null || frame.backward != before.backward || frame.reversedLayout != before.reversedLayout) {
            lower = RollingCurlEffect(spread, frame.reversedLayout)
            upper = if (spread) RollingCurlEffect(true, frame.reversedLayout) else null
        }
        previous = frame
        val scene = if (frame.backward) 1f - frame.progress else frame.progress
        val top = if (frame.backward) incoming else outgoing
        val back = if (frame.backward) outgoing else incoming
        fun face(bitmap: Bitmap, effect: RollingCurlEffect?, offset: Float) {
            if (effect == null || offset == 0f || kotlin.math.abs(offset) >= 1f) {
                canvas.drawBitmap(bitmap, 0f, 0f, null)
                return
            }
            val node = RenderNode("Doxa curl face")
            node.setPosition(0, 0, bitmap.width, bitmap.height)
            val recording = node.beginRecording()
            try {
                recording.drawBitmap(bitmap, 0f, 0f, null)
            } finally {
                node.endRecording()
            }
            node.setRenderEffect(effect.frame(bitmap.width.toFloat(), bitmap.height.toFloat(),
                offset, frame.backward, frame.dragging, dark))
            canvas.drawRenderNode(node)
        }
        when (frame.progress) {
            0f -> canvas.drawBitmap(outgoing, 0f, 0f, null)
            1f -> canvas.drawBitmap(incoming, 0f, 0f, null)
            else -> {
                face(back, upper, 1f - scene)
                face(top, lower, -scene)
            }
        }
    }

    override fun reset() {
        lower?.reset()
        upper?.reset()
        previous = null
    }
}

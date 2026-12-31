package io.github.fpqc.doxa

import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

/**
 * The emotional support pixel. A stupid hack forced on us by Google's volume overlay.
 * On a Pixel 8 Pro running Android 17, immersive playback could flash a new highlight
 * and then show a stale frame until the volume panel closed. Even TurnLab reproduced
 * it swapping immutable buffers on a stationary SurfaceControl layer.
 *
 * A transparent surface behind the reader prevented the snapback in our probe.
 * A 1x1 view failed, but a full-window
 * view backed by a single transparent pixel worked. Post once per surface lifetime.
 * No polling, extra animation frames, or interception of Android's volume keys.
 */
@Composable
internal fun ReadAloudSurface(playing: Boolean) {
    if (!playing) return
    val host = LocalView.current.rootView.findViewById<ViewGroup>(android.R.id.content) ?: return
    DisposableEffect(host) {
        val pixel = SurfaceView(host.context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            holder.setFormat(PixelFormat.TRANSLUCENT)
            holder.setFixedSize(1, 1)
            holder.addCallback(TransparentPixel)
        }
        val fill = ViewGroup.LayoutParams.MATCH_PARENT
        host.addView(pixel, 0, ViewGroup.LayoutParams(fill, fill))
        onDispose { host.removeView(pixel) }
    }
}

private object TransparentPixel : SurfaceHolder.Callback {
    override fun surfaceCreated(holder: SurfaceHolder) {
        try {
            val canvas = holder.lockHardwareCanvas()
            try {
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        } catch (_: Surface.OutOfResourcesException) {
            // Playback must still work if the compositor cannot allocate the buffer.
        } catch (_: IllegalStateException) {
            // The window lost its surface. A recreated surface gets a fresh callback.
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
    override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
}

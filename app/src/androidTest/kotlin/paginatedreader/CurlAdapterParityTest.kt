package io.github.fpqc.doxa.paginatedreader

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.filters.SdkSuppress
import io.github.fpqc.composecontent.TurnFrame
import io.github.fpqc.composecontent.ResidentMotion
import io.github.fpqc.composecontent.ResidentViewport
import io.github.fpqc.composecontent.Transition
import io.github.fpqc.doxa.shared.ui.androidRollingPageCurl
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Isolate adapter pixels from device timing. The full SurfaceFlinger check is separate. */
@SdkSuppress(minSdkVersion = 35)
class CurlAdapterParityTest {
    @get:Rule val ui = createComposeRule()

    private fun page(id: Int) = Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888).apply {
        density = Bitmap.DENSITY_NONE
        val canvas = android.graphics.Canvas(this)
        canvas.drawColor(if (id % 2 == 0) 0xffeee1cf.toInt() else 0xff293a45.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (id % 2 == 0) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            textSize = 21f
        }
        repeat(12) { canvas.drawText("Page $id   line $it", 12f + it, 32f * (it + 1), paint) }
    }

    @Test fun compareBothAdaptersAtTheSamePose() = compare(false)
    @Test fun compareRetainedLayersAtTheSamePose() = compare(true)

    private fun compare(retained: Boolean) {
        val motion = ResidentMotion(Transition.Stack)
        val pages = List(4, ::page)
        var plugIn by mutableStateOf(false)
        var index by mutableStateOf(0)
        var pose by mutableStateOf(TurnFrame(.25f, false, false, false))
        ui.setContent {
            val frame = pose
            val first = pages[index]
            val second = pages[index + 1]
            val backward = frame.backward
            val spread = index == 2
            val effect = remember(index, backward) { ResidentCurl(spread, Color.White) }
            val scene = if (backward) 1f - frame.progress else frame.progress
            val size = with(LocalDensity.current) { Modifier.size(320.toDp(), 480.toDp()) }
            Box(size.testTag("frame").background(Color.White)) {
                if (plugIn && retained) {
                    ResidentViewport(if (backward) 1 else 0, 2, motion, Modifier.fillMaxSize(),
                        reverse = frame.reversedLayout) { id ->
                        Canvas(Modifier.fillMaxSize().androidRollingPageCurl(
                            { motion.pageOffset(id) }, Color.White,
                            rightToLeft = frame.reversedLayout, spread = spread,
                            backwardProvider = { motion.backward },
                        )) {
                            drawContext.canvas.nativeCanvas.drawBitmap(if (id == 0) first else second, 0f, 0f, null)
                        }
                    }
                } else if (plugIn) {
                    Canvas(Modifier.fillMaxSize()) {
                        effect.draw(drawContext.canvas.nativeCanvas, if (backward) second else first,
                            if (backward) first else second, frame)
                    }
                } else {
                    for (top in listOf(false, true)) {
                        Canvas(Modifier.fillMaxSize().androidRollingPageCurl(
                            { if (top) -scene else 1f - scene }, Color.White,
                            rightToLeft = frame.reversedLayout, spread = spread,
                            backwardProvider = { backward }
                        )) {
                            drawContext.canvas.nativeCanvas.drawBitmap(if (top) first else second, 0f, 0f, null)
                        }
                    }
                }
            }
        }
        val node = ui.onNodeWithTag("frame")
        for (pair in 0..2) for (back in listOf(false, true)) for (progress in listOf(.1f, .3f, .5f, .75f, .9f)) {
            ui.runOnIdle {
                index = pair
                pose = TurnFrame(progress, back, pair == 1, false)
                plugIn = false
            }
            val a = node.captureToImage().toPixelMap()
            ui.runOnIdle { plugIn = true }
            if (retained) ui.runOnIdle { motion.progress(if (back) -progress else progress) }
            val b = node.captureToImage().toPixelMap()
            var outside = 0
            for (y in 0 until a.height) for (x in 0 until a.width) {
                val u = a[x, y]
                val v = b[x, y]
                if (maxOf(abs(u.red - v.red), abs(u.green - v.green), abs(u.blue - v.blue)) > 3.01f / 255) outside++
            }
            assertTrue("pair=$pair frame=$pose pixels=$outside", outside <= a.width * a.height / 1000)
        }
    }
}

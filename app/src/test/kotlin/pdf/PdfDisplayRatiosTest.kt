package io.github.fpqc.doxa.pdf

import androidx.compose.ui.graphics.Color
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.VirtualPage
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfDisplayRatiosTest {
    private val original = listOf(.5f, 2f)
    private val blank = VirtualPage.BlankPage("inserted", 100, 200)
    private val start = PdfPoint(.1f, .2f)
    private val point = PdfPoint(.6f, .26f, 32L)
    private val ink = PdfAnnotation(
        type = AnnotationType.INK, pageIndex = 1, points = listOf(start),
        color = Color.Black, strokeWidth = .01f, id = "test", identity = null,
    )

    private fun project(pageAspectRatios: List<Float>, virtualPages: List<VirtualPage>) =
            if (virtualPages.isEmpty()) {
                pageAspectRatios
            } else {
                virtualPages.map { vp ->
                    when (vp) {
                        is VirtualPage.PdfPage -> pageAspectRatios.getOrElse(vp.pdfIndex) { 1f }
                        is VirtualPage.BlankPage -> {
                            if (vp.height > 0) vp.width.toFloat() / vp.height.toFloat() else 1f
                        }
                    }
                }
            }

    private val pageAspectRatios = original
    private val snap =
        { pageIndex: Int, currentPoint: PdfPoint, startPoint: PdfPoint? ->
            if (startPoint == null) {
                currentPoint
            } else {
                val aspectRatio = pageAspectRatios.getOrElse(pageIndex) { 1f }

                val dx = (currentPoint.x - startPoint.x) * aspectRatio
                val dy = (currentPoint.y - startPoint.y)

                val angleRad = atan2(dy, dx)
                val angleDeg = (angleRad * 180 / PI)
                val absAngle = abs(angleDeg)

                val threshold = 10.0

                val isHorizontal = absAngle < threshold || abs(absAngle - 180.0) < threshold
                val isVertical = abs(absAngle - 90.0) < threshold

                if (isHorizontal) {
                    currentPoint.copy(y = startPoint.y)
                } else if (isVertical) {
                    currentPoint.copy(x = startPoint.x)
                } else {
                    currentPoint
                }
            }
        }

    fun isAnnotationHit(
        annotation: PdfAnnotation,
        hitPoint: PdfPoint,
        lastHitPoint: PdfPoint?,
        pageAspectRatio: Float,
        threshold: Float
    ): Boolean {
        if (annotation.points.isEmpty()) return false

        val effectiveThreshold = threshold + (annotation.strokeWidth / 2f)
        val thresholdSq = effectiveThreshold * effectiveThreshold

        fun distSqToEraser(px: Float, pyScaled: Float): Float {
            val e1x = hitPoint.x
            val e1yScaled = hitPoint.y / pageAspectRatio
            if (lastHitPoint == null) {
                val dx = px - e1x
                val dy = pyScaled - e1yScaled
                return dx * dx + dy * dy
            }
            val e0x = lastHitPoint.x
            val e0yScaled = lastHitPoint.y / pageAspectRatio

            val ex = e1x - e0x
            val ey = e1yScaled - e0yScaled
            val segLenSq = (ex * ex + ey * ey)
            if (segLenSq < 1e-8f) {
                val dx = px - e1x
                val dy = pyScaled - e1yScaled
                return dx * dx + dy * dy
            }
            val t = ((px - e0x) * ex + (pyScaled - e0yScaled) * ey) / segLenSq
            val tClamped = t.coerceIn(0f, 1f)
            val closestX = e0x + ex * tClamped
            val closestY = e0yScaled + ey * tClamped
            val dx = px - closestX
            val dy = pyScaled - closestY
            return dx * dx + dy * dy
        }

        if (annotation.points.size == 1) {
            val p = annotation.points[0]
            return distSqToEraser(p.x, p.y / pageAspectRatio) < thresholdSq
        }

        for (i in 0 until annotation.points.size - 1) {
            val a = annotation.points[i]
            val b = annotation.points[i + 1]

            val pax = (hitPoint.x - a.x)
            val pay = (hitPoint.y - a.y) / pageAspectRatio
            val bax = (b.x - a.x)
            val bay = (b.y - a.y) / pageAspectRatio

            val segmentLenSq = (bax * bax + bay * bay).coerceAtLeast(1e-6f)
            val t = (pax * bax + pay * bay) / segmentLenSq
            val tClamped = t.coerceIn(0f, 1f)

            val closestX = bax * tClamped
            val closestY = bay * tClamped

            val distSq = (pax - closestX) * (pax - closestX) + (pay - closestY) * (pay - closestY)

            if (distSq < thresholdSq) return true

            if (lastHitPoint != null) {
                if (distSqToEraser(a.x, a.y / pageAspectRatio) < thresholdSq) return true
                if (distSqToEraser(b.x, b.y / pageAspectRatio) < thresholdSq) return true
            }
        }

        return false
    }

    @Test fun plainDocumentReusesSourceAndMapsVirtualPagesInDisplayOrder() {
        assertSame(original, project(original, emptyList()))
        val pages = listOf(
            VirtualPage.PdfPage(1), blank, VirtualPage.PdfPage(0),
            VirtualPage.PdfPage(90), blank.copy(height = 0),
        )
        assertEquals(listOf(2f, .5f, .5f, 1f, 1f), project(original, pages))
    }

    @Test fun snapAndHitDistancesKeepTheirAspectAndInputTimestamp() {
        assertSame(point, snap(0, point, null))
        assertSame(point, snap(0, point, start))
        assertEquals(point.copy(y = start.y), snap(1, point, start))
        assertEquals(PdfPoint(.1f, .8f, 21L), snap(0, PdfPoint(.11f, .8f, 21L), start))
        val eraser = PdfPoint(.1f, .23f)
        assertFalse(isAnnotationHit(ink, eraser, null, original[0], .02f))
        assertTrue(isAnnotationHit(ink, eraser, null, original[1], .02f))
        assertTrue(isAnnotationHit(ink, eraser, PdfPoint(.1f, .16f), original[0], .02f))
    }
}

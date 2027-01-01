package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.VirtualPage
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2

/** Display indices include virtual blanks. Layout and retained ink callbacks share this projection. */
internal class PdfDisplayRatios(source: () -> List<Float>, layout: () -> List<VirtualPage>) {
    val values by derivedStateOf {
        val original = source()
        val pages = layout()
        if (pages.isEmpty()) original else pages.map { page ->
            when (page) {
                is VirtualPage.PdfPage -> original.getOrElse(page.pdfIndex) { 1f }
                is VirtualPage.BlankPage -> if (page.height > 0) page.width.toFloat() / page.height else 1f
            }
        }
    }

    operator fun get(pageIndex: Int): Float = values.getOrElse(pageIndex) { 1f }

    fun snap(pageIndex: Int, current: PdfPoint, start: PdfPoint?): PdfPoint {
        if (start == null) return current
        val dx = (current.x - start.x) * this[pageIndex]
        val dy = current.y - start.y
        val degrees = abs(atan2(dy, dx) * 180 / PI)
        return when {
            degrees < 10.0 || abs(degrees - 180.0) < 10.0 -> current.copy(y = start.y)
            abs(degrees - 90.0) < 10.0 -> current.copy(x = start.x)
            else -> current
        }
    }
}

internal fun pdfAnnotationHit(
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

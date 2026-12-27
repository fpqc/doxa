package io.github.fpqc.doxa.pdf

/** Page composables report local x, but the two outer quarters belong to the viewport. */
internal fun pdfTapStep(localX: Float, pageLeft: Float, width: Float, rtl: Boolean): Int {
    val x = pageLeft + localX
    val physical = when {
        x < width * 0.25f -> -1
        x > width * 0.75f -> 1
        else -> 0
    }
    return if (rtl) -physical else physical
}

/** A short stroke can look like a tap, and a long one like a pager drag.
 * Both must stay on this page while the ink dock owns the gesture. */
internal fun pdfInkOwnsPageGesture(drawingActive: Boolean, tool: InkType): Boolean =
    drawingActive && tool != InkType.TEXT && tool != InkType.SELECT

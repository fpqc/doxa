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

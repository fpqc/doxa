package io.github.fpqc.doxa.pdf

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import io.github.fpqc.doxa.shared.pdf.SharedPdfInkSample

/** Samples have already passed the subpixel filter. Only fingers need
 * time to distinguish a stroke from the beginning of a pinch. */
internal class PdfStrokeStart(
    private val down: Offset,
    private val slop: Float,
    type: PointerType,
) {
    private val pen = type == PointerType.Stylus || type == PointerType.Eraser
    private val pending = mutableListOf<SharedPdfInkSample>()

    fun ready(samples: List<SharedPdfInkSample>, finished: Boolean): Boolean {
        pending.addAll(samples)
        return finished || samples.any { pen || (it.position - down).getDistance() > slop }
    }

    fun drain(draw: (SharedPdfInkSample) -> Unit) {
        pending.forEach(draw)
        pending.clear()
    }
}

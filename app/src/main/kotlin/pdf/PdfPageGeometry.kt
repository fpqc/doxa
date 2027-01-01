package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.MutableFloatState

// Keep the measured slot across page replacements. A newly attached canvas of the
// same size need not report another size change. Raster and camera belong to the page.
@Stable
internal class PdfPageGeometry(
    val canvasWidthPx: MutableFloatState,
    val canvasHeightPx: MutableFloatState,
    private val raster: PdfPageRaster,
    private val camera: PdfPageCamera?,
) {
    val centeringOffsetXState = derivedStateOf { (canvasWidthPx.floatValue - raster.actualBitmapWidthPx) / 2f }
    val centeringOffsetYState = derivedStateOf { (canvasHeightPx.floatValue - raster.actualBitmapHeightPx) / 2f }
    val inputScale get() = camera?.scale ?: 1f
    val inputOffset get() = camera?.offset ?: Offset.Zero

    // A drag can span several pans and resizes. Both directions must read the
    // same live placement, even from a callback retained at pointer-down.
    fun contentToScreen(content: Offset) = pdfPageContentToScreenPoint(
        content, canvasWidthPx.floatValue, canvasHeightPx.floatValue,
        Offset(centeringOffsetXState.value, centeringOffsetYState.value), inputScale, inputOffset,
    )

    fun screenToContent(screen: Offset) = pdfPageScreenToContentPoint(
        screen, canvasWidthPx.floatValue, canvasHeightPx.floatValue,
        Offset(centeringOffsetXState.value, centeringOffsetYState.value), inputScale, inputOffset,
    )
}

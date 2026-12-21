package io.github.fpqc.doxa.pdf

import android.graphics.Rect
import androidx.compose.ui.geometry.Offset
import io.github.fpqc.doxa.shared.pdf.PdfSelectionHandle
import io.github.fpqc.doxa.shared.pdf.PdfTextSelectionEngine
import io.github.fpqc.doxa.shared.pdf.PdfTextSelectionRange
import timber.log.Timber

internal data class PdfDragSelectionUpdate(
    val activeHandle: Handle,
    val range: Pair<Int, Int>,
    val screenRects: List<Rect>
)

internal data class PdfLongPressSelection(
    val range: Pair<Int, Int>,
    val screenRects: List<Rect>,
    val text: String?
)

/**
 * Maps the character range to device rectangles. Runs inside one PDFium lock
 * acquisition; callers that already hold it (drag events, long-press) re-enter
 * without contending on the global mutex.
 */
internal suspend fun computePdfSelectionScreenRects(
    page: ReaderPage,
    textPage: ReaderTextPage,
    charRange: Pair<Int, Int>,
    bitmapWidth: Int,
    bitmapHeight: Int,
    rotation: Int
): List<Rect> {
    val (startIndex, endIndex) = charRange
    if (startIndex >= endIndex || bitmapWidth <= 0 || bitmapHeight <= 0) return emptyList()
    return PdfiumEngineProvider.withPdfium {
        val pdfRects = textPage.textPageGetRectsForRanges(
            intArrayOf(startIndex, endIndex - startIndex)
        )?.map { it.rect } ?: emptyList()
        pdfRects.mapNotNull { pdfRectF ->
            val screenRect = page.mapRectToDevice(
                startX = 0,
                startY = 0,
                sizeX = bitmapWidth,
                sizeY = bitmapHeight,
                rotate = rotation,
                coords = pdfRectF
            )
            if (screenRect.width() > 0 && screenRect.height() > 0) screenRect
            else {
                Timber.d("updateSelectionVisuals: Filtering out invalid screen rect: $screenRect")
                null
            }
        }
    }
}

/**
 * Resolves one drag sample into the next selection state, including the
 * wide-search fallback and the mapped screen rects. Returns null when the
 * sample hits no character or leaves the selection unchanged.
 */
internal suspend fun resolvePdfiumDragSelectionUpdate(
    page: ReaderPage,
    textPage: ReaderTextPage,
    touchInContent: Offset,
    pageCharCount: Int,
    currentRange: Pair<Int, Int>,
    activeHandle: Handle,
    bitmapWidth: Int,
    bitmapHeight: Int,
    rotation: Int
): PdfDragSelectionUpdate? {
    val charTolerance = 10.0
    val pdfCoords = page.mapDeviceCoordsToPage(
        startX = 0,
        startY = 0,
        sizeX = bitmapWidth,
        sizeY = bitmapHeight,
        rotate = rotation,
        deviceX = touchInContent.x.toInt(),
        deviceY = touchInContent.y.toInt()
    )
    var charIndexForUpdate = textPage.textPageGetCharIndexAtPos(
        x = pdfCoords.x.toDouble(),
        y = pdfCoords.y.toDouble(),
        xTolerance = charTolerance,
        yTolerance = charTolerance
    )

    if (charIndexForUpdate == -1) {
        val pageWidthPdfUnits = page.getPageWidthPoint()
        val wideSearchXTolerance = pageWidthPdfUnits.toDouble()
        var ySearchCoordinate = pdfCoords.y.toDouble()
        if (pageCharCount > 0) {
            val anchorCharIndex = if (activeHandle == Handle.START) {
                currentRange.first
            } else {
                (currentRange.second - 1).coerceAtLeast(0)
            }
            if (anchorCharIndex in 0 until pageCharCount) {
                val anchorCharBox = textPage.textPageGetCharBox(anchorCharIndex)
                if (anchorCharBox != null) {
                    ySearchCoordinate = (anchorCharBox.top + anchorCharBox.bottom) / 2.0
                }
            }
        }
        if (wideSearchXTolerance > 0) {
            charIndexForUpdate = textPage.textPageGetCharIndexAtPos(
                x = pdfCoords.x.toDouble(),
                y = ySearchCoordinate,
                xTolerance = wideSearchXTolerance,
                yTolerance = charTolerance * 1.5
            )
        }
    }
    if (charIndexForUpdate == -1) return null

    val sharedHandle = when (activeHandle) {
        Handle.START -> PdfSelectionHandle.START
        Handle.END -> PdfSelectionHandle.END
    }
    val update = PdfTextSelectionEngine.extendRange(
        pageCharCount = pageCharCount,
        current = PdfTextSelectionRange(currentRange.first, currentRange.second),
        activeHandle = sharedHandle,
        newCharIndex = charIndexForUpdate
    )
    val newHandle = when (update.activeHandle) {
        PdfSelectionHandle.START -> Handle.START
        PdfSelectionHandle.END -> Handle.END
    }
    val newRange = update.range.start to update.range.end
    if (newHandle == activeHandle && newRange == currentRange) return null

    val screenRects = computePdfSelectionScreenRects(
        page = page,
        textPage = textPage,
        charRange = newRange,
        bitmapWidth = bitmapWidth,
        bitmapHeight = bitmapHeight,
        rotation = rotation
    )
    return PdfDragSelectionUpdate(newHandle, newRange, screenRects)
}

/** A single tap dismisses all active selections in this reader pane, including across a spread. */
internal class PdfSelectionDismissal {
    private val selections = mutableSetOf<() -> Unit>()

    fun register(clear: () -> Unit) { selections.add(clear) }
    fun unregister(clear: () -> Unit) { selections.remove(clear) }

    fun dismiss(): Boolean {
        if (selections.isEmpty()) return false
        val active = selections.toList()
        selections.clear()
        active.forEach { it() }
        return true
    }
}

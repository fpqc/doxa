package io.github.fpqc.doxa.pdf

import android.graphics.Rect
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

internal sealed interface PdfTapHit {
    data class Destination(val page: Int) : PdfTapHit
    data class Url(val value: String) : PdfTapHit
    data class Comment(val annotation: EmbeddedAnnotation, val anchor: Rect) : PdfTapHit
    data class Note(val id: String) : PdfTapHit
    data object Refresh : PdfTapHit
    data object Consumed : PdfTapHit
    data object Background : PdfTapHit
}

// Leave the native page and the IO dispatcher before invoking any reader callbacks.
// Cancellation during lookup must never turn a stale tap into a fallback gesture.
internal suspend fun ReaderDocument.lookupPdfNativeTap(
    pageIndex: Int?,
    width: Int,
    height: Int,
    rotation: Int,
    point: Offset,
): PdfNativeTapResult? = if (pageIndex == null) null else withContext(Dispatchers.IO) {
    try {
        openPage(pageIndex)?.use { page ->
            (page as? PdfPageWrapper)?.resolveNativeTap(
                documentWrapper = this@lookupPdfNativeTap as? PdfDocumentWrapper,
                bitmapWidthPx = width,
                bitmapHeightPx = height,
                pageRotation = rotation,
                deviceX = point.x.toInt(),
                deviceY = point.y.toInt(),
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.tag("PdfInteraction").e(e, "Interaction error")
        null
    }
}

internal fun resolvePdfTapHit(
    point: Offset,
    native: PdfNativeTapResult?,
    annotations: List<Pair<EmbeddedAnnotation, Rect>>,
    highlights: List<Pair<PdfUserHighlight, List<Rect>>>,
    links: List<PageLink>,
    annotationTolerance: Float,
    highlightTolerance: Float,
): PdfTapHit {
    if (native?.resolvedNativePointer == true) {
        val link = native.linkInfo
        if (link != null) {
            if (link.startsWith("URI:")) return PdfTapHit.Url(link.substringAfter("URI:"))
            if (link.startsWith("PAGE:")) {
                val page = link.substringAfter("PAGE:").toIntOrNull()
                if (page != null && page >= 0) return PdfTapHit.Destination(page)
            }
        }
        if (native.clickHandled) return PdfTapHit.Refresh
    }

    // Topmost comment wins even if a note overlaps it. Embedded links (subtype 2)
    // are handled separately. Preserve Rect.contains integer, half-open hit bounds.
    val x = point.x.toInt()
    val y = point.y.toInt()
    annotations.findLast { (item, rect) ->
        item.subtype != 2 &&
            x >= (minOf(rect.left, rect.right) - annotationTolerance).toInt() &&
            x < (maxOf(rect.left, rect.right) + annotationTolerance).toInt() &&
            y >= (minOf(rect.top, rect.bottom) - annotationTolerance).toInt() &&
            y < (maxOf(rect.top, rect.bottom) + annotationTolerance).toInt()
    }?.let { (item, rect) -> return PdfTapHit.Comment(item, rect) }

    highlights.findLast { (_, rects) ->
        rects.any {
            point.x >= it.left - highlightTolerance && point.x <= it.right + highlightTolerance &&
                point.y >= it.top - highlightTolerance && point.y <= it.bottom + highlightTolerance
        }
    }?.let { return PdfTapHit.Note(it.first.id) }

    val link = links.firstOrNull { it.tapBounds.contains(x, y) } ?: return PdfTapHit.Background
    val page = link.destPageIdx
    if (page != null && page >= 0) return PdfTapHit.Destination(page)
    return link.url?.let { PdfTapHit.Url(it) } ?: PdfTapHit.Consumed
}

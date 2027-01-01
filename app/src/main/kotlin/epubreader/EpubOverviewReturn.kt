package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import kotlinx.coroutines.CompletableDeferred
import kotlin.math.roundToInt

/** The chapter-relative page survives corrections to earlier chapter lengths. */
internal data class OverviewPagePosition(val chapter: Int, val offset: Int)

/** A visit survives rotation. Only the originating layout can interpret a page offset. */
internal class EpubOverviewOrigin(
    val marker: EpubOverviewReturn,
    private val layout: Any,
    private val locator: Locator?,
    private val fromSearch: Boolean = false,
) {
    // Search can supply a more precise origin, even within the current layout.
    fun needsResolution(currentLayout: Any) = layout !== currentLayout || fromSearch

    suspend fun resolve(book: BookPaginator?): Int? = locator?.let { book?.findStablePageForLocator(it) }
}

internal class EpubOverviewReturn(val position: OverviewPagePosition) {
    // A thumbnail may be shared by several visits. Only the visit initiated by
    // this search owns its exact text anchor.
    fun jumpOrigin(layout: Any, searchAnchor: Locator? = null) =
        EpubOverviewOrigin(this, layout, searchAnchor, fromSearch = searchAnchor != null)

    var thumbnail by mutableStateOf<ImageBitmap?>(null)
        private set

    @Composable
    fun capture(): Modifier {
        if (thumbnail != null) return Modifier
        val layer = rememberGraphicsLayer()
        val drawn = remember(layer) { CompletableDeferred<Unit>() }
        LaunchedEffect(layer) {
            drawn.await()
            thumbnail = layer.toImageBitmap()
        }
        return Modifier.drawWithContent {
            if (!drawn.isCompleted && size.height > 0f && size.width > 0f) {
                val maxWidth = 44.dp.roundToPx()
                val maxHeight = 40.dp.roundToPx()
                val aspect = size.width / size.height
                val fitted = if (aspect < maxWidth.toFloat() / maxHeight) {
                    IntSize((maxHeight * aspect / 2).roundToInt().coerceAtLeast(1) * 2, maxHeight)
                } else {
                    IntSize(maxWidth, (maxWidth / aspect).roundToInt().coerceAtLeast(1))
                }
                val source = size
                layer.record(size = fitted) {
                    scale(fitted.width / source.width, fitted.height / source.height, Offset.Zero) {
                        this@drawWithContent.drawContent()
                    }
                }
                drawn.complete(Unit)
            }
            drawContent()
        }
    }
}

package com.aryan.reader.epubreader

import androidx.compose.animation.core.EaseInQuad
import androidx.compose.animation.core.EaseOutQuad
import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.PagerState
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
import kotlinx.coroutines.CompletableDeferred
import kotlin.math.abs
import kotlin.math.roundToInt

/** The chapter-relative page survives corrections to earlier chapter lengths. */
internal data class OverviewPagePosition(val chapter: Int, val offset: Int)

internal class EpubOverviewReturn(val position: OverviewPagePosition) {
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
                val factor = 144f / size.height
                layer.record(size = IntSize((size.width * factor).roundToInt().coerceAtLeast(1), 144)) {
                    scale(factor, Offset.Zero) { this@drawWithContent.drawContent() }
                }
                drawn.complete(Unit)
            }
            drawContent()
        }
    }
}

internal suspend fun PagerState.jumpToOverviewBookmark(target: Int, reduceMotion: Boolean) {
    if (target !in 0 until pageCount) return
    val start = currentPage
    val distance = abs(target - start)
    if (reduceMotion || distance == 0) {
        scrollToPage(target)
    } else if (distance <= 4) {
        animateScrollToPage(target, animationSpec = tween(320 + 55 * distance, easing = EaseInOutSine))
    } else {
        val direction = if (target > start) 1 else -1
        animateScrollToPage(start + 2 * direction, animationSpec = tween(230, easing = EaseInQuad))
        scrollToPage(target - 2 * direction)
        animateScrollToPage(target, animationSpec = tween(310, easing = EaseOutQuad))
    }
}

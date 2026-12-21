package io.github.fpqc.doxa.paginatedreader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.launch
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

@Composable
internal fun EpubOverviewPager(
    state: PagerState,
    modifier: Modifier,
    reverseLayout: Boolean,
    readingPageModifier: (Int) -> Modifier = { Modifier },
    pageForSlot: ((Int) -> Int)? = null,
    captureOverviewPage: @Composable (Int) -> Modifier = { Modifier },
    bookmarkCorner: @Composable (Int) -> Unit,
    onSelect: ((Int) -> Unit)?,
    animationMillis: Int,
    taps: EbookTaps? = null,
    page: @Composable (index: Int, reading: Boolean) -> Unit,
) {
    val progress by animateFloatAsState(
        if (onSelect == null) 0f else 1f, tween(animationMillis), label = "Page overview"
    )
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val pageWidth = constraints.maxWidth
        val pageHeight = constraints.maxHeight
        val inset = maxWidth * (0.15f * progress)
        val density = LocalDensity.current.density
        val overviewFling = if (onSelect != null && animationMillis != 0) {
            val maxVelocity = LocalViewConfiguration.current.maximumFlingVelocity
            val view = LocalView.current
            remember(state, density, maxVelocity, view) {
                OverviewFlingBehavior(state, density, maxVelocity) { view.display?.refreshRate }
            }
        } else null
        val scope = rememberCoroutineScope()
        val forwardToRight = reverseLayout xor (LocalLayoutDirection.current == LayoutDirection.Rtl)
        HorizontalPager(
            state = state,
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainer).then(
                when {
                    overviewFling != null -> Modifier.observeOverviewTouches(overviewFling)
                    progress == 0f && onSelect == null && !state.isScrollInProgress ->
                        captureOverviewPage(state.settledPage)
                    else -> Modifier
                }
            ),
            contentPadding = PaddingValues(horizontal = inset),
            pageSpacing = 8.dp * progress,
            beyondViewportPageCount = 1,
            reverseLayout = reverseLayout,
            flingBehavior = when {
                overviewFling != null -> overviewFling
                onSelect == null -> PagerDefaults.flingBehavior(state)
                else -> PagerDefaults.flingBehavior(
                    state = state,
                    pagerSnapDistance = PagerSnapDistance.atMost(8),
                    snapAnimationSpec = tween(0, easing = androidx.compose.animation.core.EaseOutCubic)
                )
            }
        ) { slot ->
            val index = pageForSlot?.invoke(slot) ?: slot
            val reading = progress == 0f && onSelect == null
            // Keep one composition per lazy item. Curl z-order belongs on this outer Box.
            val frame = if (reading) {
                readingPageModifier(index)
            } else {
                // Measure at reading size so the thumbnail keeps the same lines and page breaks.
                Modifier.layout { measurable, slot ->
                    val child = measurable.measure(Constraints.fixed(pageWidth, pageHeight))
                    val scale = slot.maxWidth.toFloat() / pageWidth.coerceAtLeast(1)
                    layout(slot.maxWidth, (pageHeight * scale).toInt()) {
                        child.placeWithLayer(0, 0) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = scale
                            scaleY = scale
                            clip = true
                        }
                    }
                }.then(captureOverviewPage(index))
            }
            val zoomable = reading && slot == state.settledPage && pageForSlot == null
            val zoomFrame = frame.ebookZoom(zoomable, taps = taps) { dx ->
                val target = slot + if ((dx > 0) == forwardToRight) 1 else -1
                if (target in 0 until state.pageCount && !state.isScrollInProgress) {
                    scope.launch { state.animateScrollToPage(target) }
                }
            }
            Box(zoomFrame) {
                page(index, reading)
                if (onSelect != null) {
                    Box(Modifier.matchParentSize().clickable { onSelect(index) })
                }
                if (!reading) {
                    Box(Modifier.align(AbsoluteAlignment.TopRight)) { bookmarkCorner(index) }
                }
            }
        }
    }
}

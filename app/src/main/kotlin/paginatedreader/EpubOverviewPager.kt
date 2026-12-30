package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.graphics.toArgb
import io.github.fpqc.composecontent.Transition
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import io.github.fpqc.composecontent.ResidentMotion
import io.github.fpqc.composecontent.ResidentViewport
import io.github.fpqc.doxa.epubreader.PaginatedJump
import io.github.fpqc.doxa.epubreader.ReaderExperiments
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

// Play Books leaves 24 dp between previews at 448 dp. On narrow screens shrink the
// gap with the page so a similar fraction of each neighbour stays visible and tappable.
internal fun overviewPreviewGap(width: Dp): Dp = minOf(24.dp, width * (24f / 448f))

// The Play Books card measures 14 px at 360 dpi. Layer outlines are scaled
// with the page, so 9 dp at reading size becomes 6.3 dp in the overview.
internal fun overviewCornerRadius(progress: Float): Dp = 9.dp * progress.coerceIn(0f, 1f)

// The page starts behind the status strip. Move its top edge and scale its full
// height on the same timeline, so the first line never jumps between two insets.
internal fun overviewPaperTop(inset: Int, target: Int, progress: Float): Int =
    (target * progress - inset * (1f - progress)).roundToInt()

@Composable
internal fun EpubOverviewPager(
    state: PagerState,
    modifier: Modifier,
    reverseLayout: Boolean,
    readingPageModifier: (Int) -> Modifier = { Modifier },
    pageForSlot: ((Int) -> Int)? = null,
    bookmarkCorner: @Composable (Int) -> Unit,
    onSelect: ((Int) -> Unit)?,
    animationMillis: Int,
    taps: EbookTaps? = null,
    jump: PaginatedJump? = null,
    retainedPageModifier: (Int, ResidentMotion) -> Modifier = { _, _ -> Modifier },
    turnAnimation: Boolean = true,
    chrome: OverviewChrome? = null,
    page: @Composable (index: Int, reading: Boolean) -> Unit,
) {
    val progress by animateFloatAsState(
        if (onSelect == null) 0f else 1f, tween(animationMillis), label = "Page overview"
    )
    // Only one layout owns the cursor. Keep the preview pager through the exit zoom
    // so its final page and the first retained spread agree even after a long jump.
    val retained = ReaderExperiments.composeContent
    if (retained && jump != null && state.pageCount > 0 && onSelect == null && progress == 0f) {
        val reverse = reverseLayout xor (LocalLayoutDirection.current == LayoutDirection.Rtl)
        ResidentSpreads(state, jump, modifier, reverse, taps, if (turnAnimation) animationMillis else 0,
            retainedPageModifier, page)
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val pageWidth = constraints.maxWidth
        val pageHeight = constraints.maxHeight
        val preview = previewFrame(maxWidth, maxHeight, chrome)
        val inset = maxWidth * ((1f - preview.scale) * .5f * progress)
        val paperInset = chrome?.paperInset ?: 0.dp
        val insetPx = with(LocalDensity.current) { paperInset.roundToPx() }
        val paperTop = overviewPaperTop(insetPx, with(LocalDensity.current) { preview.top.roundToPx() }, progress)
        val previewShape = remember(progress) { RoundedCornerShape(overviewCornerRadius(progress)) }
        val density = LocalDensity.current.density
        val overviewFling = if (onSelect != null && animationMillis != 0) {
            val maxVelocity = LocalViewConfiguration.current.maximumFlingVelocity
            val view = LocalView.current
            remember(state, density, maxVelocity, view, retained) {
                OverviewFlingBehavior(state, density, maxVelocity, carryMomentum = retained) { view.display?.refreshRate }
            }
        } else null
        val scope = rememberCoroutineScope()
        val forwardToRight = reverseLayout xor (LocalLayoutDirection.current == LayoutDirection.Rtl)
        HorizontalPager(
            state = state,
            // Fade the exposed paper surround with the zoom, including the last frame
            // before retained pages take over. The status inset fades with the toolbar.
            modifier = modifier.background(
                MaterialTheme.colorScheme.surfaceContainer.copy(alpha = progress.coerceIn(0f, 1f))
            ).then(
                if (overviewFling != null) Modifier.observeOverviewTouches(overviewFling) else Modifier
            ),
            verticalAlignment = Alignment.Top,
            contentPadding = PaddingValues(horizontal = inset),
            pageSpacing = overviewPreviewGap(maxWidth) * progress,
            // The slider seeks directly across many spreads. Compose still measures every
            // visible card (including slivers), without two extra offscreen spreads per seek.
            beyondViewportPageCount = if (onSelect != null && jump?.followingPreview?.invoke() == true) 0 else 1,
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
                    val child = measurable.measure(Constraints.fixed(pageWidth, pageHeight + insetPx))
                    val scale = slot.maxWidth.toFloat() / pageWidth.coerceAtLeast(1)
                    // Keep the slot bounded even on the first frame, when the strip
                    // starts above it. The transformed card owns its own tap target.
                    layout(slot.maxWidth, pageHeight) {
                        child.placeWithLayer(0, paperTop) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = scale
                            scaleY = scale
                            shape = previewShape
                            clip = true
                        }
                    }
                }
            }
            val zoomable = reading && slot == state.settledPage && pageForSlot == null
            // Pin the moving slot before clipping zoom. A clip outside the counter-translation
            // cuts the stationary page at the moving slot edge during reverse turns.
            val zoomFrame = frame.ebookZoom(zoomable, taps = taps) { dx ->
                val target = slot + if ((dx > 0) == forwardToRight) 1 else -1
                if (target in 0 until state.pageCount && !state.isScrollInProgress) {
                    scope.launch { state.animateScrollToPage(target) }
                }
            }
            Box(zoomFrame) {
                val strip = if (reading) 0.dp else paperInset
                if (strip > 0.dp) {
                    Spacer(Modifier.fillMaxWidth().height(strip).then(requireNotNull(chrome).paper))
                }
                Box(Modifier.fillMaxSize().padding(top = strip)) { page(index, reading) }
                if (onSelect != null) {
                    Box(Modifier.matchParentSize().clickable { onSelect(index) })
                }
                if (!reading) {
                    Box(Modifier.align(AbsoluteAlignment.TopRight)) { bookmarkCorner(index) }
                }
            }
        }
        // A single caption stays still while the strip is dragged. It follows
        // the new logical page only when snapping finishes.
        if (progress == 1f && onSelect != null && chrome != null && preview.captionCenter > 0.dp) {
            val slot = state.settledPage
            chrome.caption(pageForSlot?.invoke(slot) ?: slot)?.let { text ->
                Text(
                    text,
                    modifier = Modifier.align(Alignment.Center)
                        .offset(y = preview.captionCenter - maxHeight / 2)
                        .padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@androidx.annotation.RequiresApi(35)
@Composable
private fun ResidentSpreads(
    state: PagerState,
    jump: PaginatedJump,
    modifier: Modifier,
    reverse: Boolean,
    taps: EbookTaps?,
    animationMillis: Int,
    retainedPageModifier: (Int, ResidentMotion) -> Modifier,
    page: @Composable (Int, Boolean) -> Unit,
) {
    val useCurl = animationMillis > 0 && ReaderExperiments.pager.style(io.github.fpqc.doxa.shared.ui.LocalPageTurnStyle.current?.style) != null
    val motion = remember(jump, useCurl) {
        val effect = if (useCurl) Transition.Stack else Transition.Slide
        ResidentMotion(effect, ReaderExperiments::fallback)
    }
    DisposableEffect(jump, motion) {
        jump.motion = motion
        onDispose { jump.motion = null }
    }
    val scope = rememberCoroutineScope()
    val count = state.pageCount
    val center = state.currentPage.coerceIn(0, count - 1)
    Box(modifier) {
        // Existing navigation and restore call PagerState.scrollToPage, which awaits first layout.
        // This empty position mirror owns no content, gesture handling or animation.
        HorizontalPager(
            state = state, modifier = Modifier.fillMaxSize().clearAndSetSemantics {},
            userScrollEnabled = false
        ) { Box(Modifier.fillMaxSize()) }
        ResidentViewport(center, count, motion, Modifier.fillMaxSize(), reverse,
            background = MaterialTheme.colorScheme.surfaceContainer.toArgb()
        ) { index ->
            val drag = rememberDraggableState { motion.dragBy(it) }
            val face = if (useCurl) retainedPageModifier(index, motion) else Modifier
            Box(Modifier.fillMaxSize().then(face).draggable(
                state = drag,
                orientation = Orientation.Horizontal,
                interactionSource = jump.contentDrags,
                onDragStopped = { velocity ->
                    motion.target(velocity)?.let { jump.present(it, if (animationMillis == 0) 0 else 220) }
                }
            ).ebookZoom(index == center, taps = taps) { dx ->
                val target = index + if ((dx > 0) == reverse) 1 else -1
                if (target in 0 until count) scope.launch { jump.present(target, animationMillis) }
            }) {
                page(index, true)
            }
        }
    }
}

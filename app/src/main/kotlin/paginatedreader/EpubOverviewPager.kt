package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import io.github.fpqc.composecontent.StripProjection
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Play Books leaves 24 dp between previews at 448 dp. On narrow screens shrink the
// gap with the page so a similar fraction of each neighbour stays visible and tappable.
internal fun overviewPreviewGap(width: Dp): Dp = minOf(24.dp, width * (24f / 448f))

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
    page: @Composable (index: Int, reading: Boolean) -> Unit,
) {
    if (android.os.Build.VERSION.SDK_INT >= 35 && ReaderExperiments.composeContent &&
        jump != null && state.pageCount > 0
    ) {
        val reverse = reverseLayout xor (LocalLayoutDirection.current == LayoutDirection.Rtl)
        ResidentSpreads(state, jump, modifier, reverse, taps, if (turnAnimation) animationMillis else 0,
            retainedPageModifier, bookmarkCorner, onSelect, animationMillis, page)
        return
    }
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
                if (overviewFling != null) Modifier.observeOverviewTouches(overviewFling) else Modifier
            ),
            contentPadding = PaddingValues(horizontal = inset),
            pageSpacing = overviewPreviewGap(maxWidth) * progress,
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
    bookmarkCorner: @Composable (Int) -> Unit,
    onSelect: ((Int) -> Unit)?,
    overviewMillis: Int,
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
    BoxWithConstraints(modifier) {
        // Existing navigation and restore call PagerState.scrollToPage, which awaits first layout.
        // This empty position mirror owns no content, gesture handling or animation.
        HorizontalPager(
            state = state, modifier = Modifier.fillMaxSize().clearAndSetSemantics {},
            userScrollEnabled = false
        ) { Box(Modifier.fillMaxSize()) }
        val gap = with(LocalDensity.current) { overviewPreviewGap(maxWidth).toPx() }
        ResidentViewport(center, count, motion, Modifier.fillMaxSize(), reverse,
            overview = onSelect != null, gapPixels = gap, durationMillis = overviewMillis,
            background = MaterialTheme.colorScheme.surfaceContainer.toArgb()
        ) { slot ->
            val index = if (onSelect == null) slot else jump.pageForSlot?.invoke(slot) ?: slot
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
                page(index, onSelect == null)
                if (onSelect != null) {
                    Box(Modifier.align(AbsoluteAlignment.TopRight)) { bookmarkCorner(index) }
                }
            }
        }
        if (onSelect != null) {
            ResidentOverviewInput(state, jump, motion, reverse, gap, overviewMillis, onSelect)
        }
    }
}

@androidx.annotation.RequiresApi(35)
@Composable
private fun BoxWithConstraintsScope.ResidentOverviewInput(
    state: PagerState,
    jump: PaginatedJump,
    motion: ResidentMotion,
    reverse: Boolean,
    gap: Float,
    duration: Int,
    onSelect: (Int) -> Unit,
) {
    val select by rememberUpdatedState(onSelect)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val maximum = LocalViewConfiguration.current.maximumFlingVelocity
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    if (width == 0 || height == 0) return
    val projection = remember(width, height, gap) { StripProjection(width, height, .70f, gap) }
    val drive = remember(state, motion, reverse, projection, density, maximum) {
        ResidentOverviewDrive(state, motion, if (reverse) -1 else 1, projection.stride,
            density * 986f / 3f, OverviewSpline(maxVelocityDp = maximum.toDouble() / density))
    }
    DisposableEffect(jump, drive) {
        jump.overviewDrive = drive
        onDispose {
            jump.overviewDrive = null
            drive.stop()
        }
    }
    val center = state.currentPage
    androidx.compose.runtime.SideEffect { drive.synchronize(center) }
    val drag = rememberDraggableState(drive::drag)
    Box(Modifier.fillMaxSize().draggable(
        drag, Orientation.Horizontal,
        onDragStopped = { velocity -> scope.launch { drive.release(velocity, duration > 0) } }
    ).pointerInput(drive, jump) {
        var pressedPage: Int? = null
        detectTapGestures(
            onPress = { point ->
                // Cancelling a jump clears the route. Resolve the visible card first.
                pressedPage = drive.pageAt(point.x, point.y, projection)?.let { jump.pageForSlot?.invoke(it) ?: it }
                drive.press()
            },
            onTap = {
                val page = pressedPage
                if (page != null) select(page) else scope.launch { drive.release(0f, duration > 0) }
            }
        )
    })
}

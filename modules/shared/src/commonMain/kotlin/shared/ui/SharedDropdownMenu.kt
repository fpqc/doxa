package io.github.fpqc.doxa.shared.ui

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

/**
 * Full-window dismissal keeps outside taps separate from menu item semantics, even in a sheet.
 * The popup enters over 120 ms and dismisses immediately. [sharedDropdownMenuPlacement] reproduces material's
 * `DropdownMenuPositionProvider` candidate ordering.
 *
 * @param expanded whether the menu is open.
 * @param onDismissRequest invoked when the user taps outside the menu.
 * @param offset offset from the anchor's top-start, matching `DropdownMenu`'s `offset`.
 * @param scrimColor dims the surface behind the menu; transparent keeps material's plain
 *   outside-tap layer, which is what the command menus want.
 * @param horizontalMargin keeps a window-edge-aligned menu off the screen edge.
 * @param useIntrinsicWidth sizes the card to its widest row. A panel that already lays itself
 *   out (fixed width, lazy rows) must opt out: intrinsic measurement is not supported for
 *   [androidx.compose.foundation.lazy.LazyColumn], which subcomposes its items.
 * @param content the menu items.
 */
@Composable
fun SharedDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 0.dp),
    scrimColor: Color = Color.Transparent,
    horizontalMargin: Dp = 0.dp,
    useIntrinsicWidth: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {

    // The anchor is this composable's parent in the layout, which is exactly the box
    // `DropdownMenu` measures itself against. A zero-size child reports its parent's
    // window bounds without affecting layout.
    var anchorBounds by remember { mutableStateOf(IntRect.Zero) }
    var menuSize by remember { mutableStateOf(IntSize.Zero) }


    // Zero-size probe: reports the anchor (this node's parent in the layout) in window
    // coordinates, which is the same box `DropdownMenu` measures itself against.
    Box(
        Modifier
            .size(0.dp)
            .onGloballyPositioned { coordinates ->
                anchorBounds = (coordinates.parentLayoutCoordinates?.boundsInWindow()
                    ?: coordinates.boundsInWindow()).roundToIntRect()
            },
    )

    if (!expanded) return
    val (placement, maxHeight) = menuGeometry(offset, horizontalMargin, anchorBounds, menuSize)

    Popup(
        // Our own tap layer handles dismissal, so the framework's (broken on iOS)
        // outside-press path is disabled to keep a single, predictable code path.
        // `focusable` must stay on: a non-focusable popup would not receive key events
        // (hardware back / escape) and would let those reach the surface behind. Back and
        // escape still route here, which is what closes the panel.
        onDismissRequest = onDismissRequest,
        properties = SharedDropdownMenuPopupProperties,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
        ) {
            // Scrim is a *sibling behind* the card, never its parent: a `clickable`
            // ancestor merges its descendants' semantics, which collapsed the entire
            // menu into one screen-sized accessibility node.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismissRequest,
                    ),
            )
            MenuCard(modifier, useIntrinsicWidth, content, placement, maxHeight, { menuSize = it })
        }
    }
}

@Composable
private fun menuGeometry(
    offset: DpOffset,
    horizontalMargin: Dp,
    anchorBounds: IntRect,
    menuSize: IntSize,
): Pair<SharedDropdownMenuPlacement, Dp> {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val windowSize = LocalWindowInfo.current.containerSize
    /**
     * A `Popup` is its own window, and that window does not start at the host window's origin:
     * Android places it at `getWindowVisibleDisplayFrame`, so its content begins below the status
     * bar and ends above the navigation bar. [anchorBounds] is measured in host-window
     * coordinates while the card is painted in popup-content coordinates, so placement has to
     * move into the popup's space first or the menu lands one inset below its button — measured at
     * 74px on a 1080x2400 Android device, which read as a gap between the toolbar and the menu.
     *
     * The inset is read *here*, outside the `Popup`: inside it every inset reports 0 because the
     * popup window has already consumed them, and no in-popup API exposes the window's position
     * (`boundsInWindow()` and `boundsInRoot()` are both popup-local). [WindowInsets.safeDrawing]
     * mirrors the visible display frame that positions the popup, so it is the matching value.
     */
    val safeInsets = WindowInsets.safeDrawing
    val popupSpaceInsets = SharedDropdownMenuInsets(
        left = safeInsets.getLeft(density, layoutDirection),
        top = safeInsets.getTop(density),
        right = safeInsets.getRight(density, layoutDirection),
        bottom = safeInsets.getBottom(density),
    )
    // Everything below works in popup-content coordinates, so the card's offset needs no
    // correction and the fit checks are measured against the area the menu can actually use.
    val popupSpace = sharedDropdownMenuPopupSpace(anchorBounds, windowSize, popupSpaceInsets)
    val placement = sharedDropdownMenuPlacement(
        anchorBounds = popupSpace.anchor,
        menuSize = menuSize,
        windowSize = popupSpace.drawableSize,
        contentOffset = offset,
        density = density,
        layoutDirection = layoutDirection,
        horizontalMargin = horizontalMargin,
    )
    val maxMenuHeight = sharedDropdownMenuMaxHeight(popupSpace.anchor, popupSpace.drawableSize, density)
    return placement to with(density) { maxMenuHeight.toDp() }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.MenuCard(
    modifier: Modifier,
    useIntrinsicWidth: Boolean,
    content: @Composable ColumnScope.() -> Unit,
    placement: SharedDropdownMenuPlacement,
    maxHeight: Dp,
    onSize: (IntSize) -> Unit,
) {
    val scrollState = rememberScrollState()
    val transition = rememberTransition(remember { MutableTransitionState(false).apply { targetState = true } }, "SharedDropdownMenu")
    val scale by transition.animateFloat(
        transitionSpec = { tween(durationMillis = SharedDropdownMenuInTransitionMillis, easing = LinearOutSlowInEasing) },
        label = "scale",
    ) { if (it) 1f else 0.8f }
    val alpha by transition.animateFloat(
        transitionSpec = { tween(durationMillis = 30) },
        label = "alpha",
    ) { if (it) 1f else 0f }
    Card(
        modifier = modifier
            .align(Alignment.TopStart)
            .offset { placement.offset }
            .heightIn(max = maxHeight)
            .then(if (useIntrinsicWidth) Modifier.width(IntrinsicSize.Max) else Modifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = placement.transformOrigin
            }
            .alpha(alpha)
            .onGloballyPositioned { onSize(it.size) },
        shape = SharedDropdownMenuShape,
        colors = CardDefaults.cardColors(),
        elevation = CardDefaults.cardElevation(defaultElevation = SharedDropdownMenuElevation),
    ) {
        Column(
            modifier = Modifier
                .padding(vertical = SharedDropdownMenuVerticalPadding)
                .verticalScroll(scrollState),
            content = content,
        )
    }
}

private val SharedDropdownMenuShape = RoundedCornerShape(12.dp)
private val SharedDropdownMenuElevation = 8.dp
private val SharedDropdownMenuVerticalPadding = 8.dp
private const val SharedDropdownMenuInTransitionMillis = 120

internal val SharedDropdownMenuPopupProperties = PopupProperties(
    focusable = true,
    dismissOnBackPress = true,
    dismissOnClickOutside = false,
    clippingEnabled = true,
)

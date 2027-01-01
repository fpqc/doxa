package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ui.SharedEpubSliderMarkerHeight
import io.github.fpqc.doxa.shared.ui.SharedEpubSliderRowHeight
import io.github.fpqc.doxa.shared.ui.SharedReaderEpubBottomBarHeight

/** The paper and top controls must agree even while transient system bars move. */
@Composable
internal fun readerTopInset(mode: SystemUiMode, measured: Dp): Dp {
    val configuration = LocalConfiguration.current
    var fallback by remember(configuration.orientation, configuration.densityDpi) { mutableStateOf(0.dp) }
    if (measured > fallback) SideEffect { fallback = measured }
    if (mode == SystemUiMode.HIDDEN) return 0.dp
    val stable = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
    return stable.takeIf { it > 0.dp } ?: maxOf(measured, fallback).takeIf { it > 0.dp } ?: 24.dp
}

internal class ReaderBottomInsets(val system: Dp, val toolbar: Dp, hasTools: Boolean) {
    val controls = toolbar + if (hasTools) SharedReaderEpubBottomBarHeight else 0.dp
    val overview = controls + SharedEpubSliderRowHeight + SharedEpubSliderMarkerHeight

    fun markerInset(visible: Boolean) = if (visible) SharedEpubSliderMarkerHeight else 0.dp

    fun search(sliderHeight: Dp, markerInset: Dp): Dp =
        (sliderHeight - SharedEpubSliderMarkerHeight + markerInset).coerceAtLeast(0.dp)
}

internal fun ControlLayout.hasBottomTools(space: BarSpace): Boolean =
    space.bottom > 0 && get(Place.BOTTOM).isNotEmpty()

@Composable
internal fun readerBottomInsets(mode: SystemUiMode, vertical: Boolean, layout: ControlLayout): ReaderBottomInsets {
    val system = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // Hold the clipping boundary steady during the overview zoom in both directions.
    val toolbar = if (mode == SystemUiMode.SYNC && !vertical) {
        WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    } else system
    val hasTools = layout.hasBottomTools(rememberBarSpace())
    return remember(system, toolbar, hasTools) { ReaderBottomInsets(system, toolbar, hasTools) }
}

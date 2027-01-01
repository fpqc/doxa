package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.SystemUiMode
import io.github.fpqc.doxa.shared.ui.rememberAnimatedDpState

internal fun pdfTopInset(
    showBars: Boolean,
    editing: Boolean,
    toolbarEnabled: Boolean,
    mode: SystemUiMode,
    statusBar: Dp,
    tabs: Boolean,
    split: Boolean,
): Dp {
    if (!showBars || editing || !toolbarEnabled) return 0.dp
    // SYNC shows the status bar with the toolbar. A split workspace already includes it.
    val status = if (!split && mode != SystemUiMode.HIDDEN) statusBar else 0.dp
    return 56.dp + status + if (tabs) PdfTabStripHeight else 0.dp
}

/** One animation per pane. Only layout reads the returned state. */
@Composable
internal fun rememberPdfOverlayInset(target: Dp): State<Dp> =
    rememberAnimatedDpState(target, durationMillis = 200)

/** A moving dock reserves only its preview edge. A stationary dock retains its own edge. */
internal fun pdfDockInset(
    edge: DockLocation,
    editing: Boolean,
    dock: DockLocation,
    dragging: Boolean,
    preview: DockLocation?,
    mode: SystemUiMode,
    systemInset: Dp,
): Dp {
    if (!editing || (preview != edge && (dragging || dock != edge))) return 0.dp
    return PdfMainDockHeight + if (mode == SystemUiMode.DEFAULT) systemInset else 0.dp
}

/** The pane already subtracts workspace insets. In Sync, system bars follow reader chrome. */
internal fun pdfPlaybackInset(
    standardBars: Boolean,
    bottomEnabled: Boolean,
    mode: SystemUiMode,
    navigation: Dp,
): Dp {
    val toolbar = if (standardBars && bottomEnabled) 56.dp else 0.dp
    val system = if (mode == SystemUiMode.DEFAULT || (mode == SystemUiMode.SYNC && standardBars)) navigation else 0.dp
    return toolbar + 16.dp + system
}

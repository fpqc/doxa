package io.github.fpqc.doxa.pdf

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.SystemUiMode
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfOverlayGeometryTest {
    private fun top(
        mode: SystemUiMode = SystemUiMode.DEFAULT,
        visible: Boolean = true,
        edit: Boolean = false,
        enabled: Boolean = true,
        split: Boolean = false,
        tabs: Boolean = false,
    ) = pdfTopInset(visible, edit, enabled, mode, 24.dp, tabs, split)

    @Test fun toolbarVisibilityAndSplitStatusBar() {
        assertEquals(80.dp, top())
        assertEquals(128.dp, top(SystemUiMode.SYNC, tabs = true))
        assertEquals(104.dp, top(split = true, tabs = true))
        assertEquals(56.dp, top(SystemUiMode.HIDDEN))
        assertEquals(0.dp, top(visible = false, tabs = true))
        assertEquals(0.dp, top(edit = true))
        assertEquals(0.dp, top(enabled = false))
    }

    @Test fun dockReleasesItsEdgeDuringDragAndReservesThePreview() {
        fun height(edge: DockLocation, drag: Boolean, preview: DockLocation?, inset: Int = 24,
                   mode: SystemUiMode = SystemUiMode.DEFAULT, edit: Boolean = true) =
            pdfDockInset(edge, edit, DockLocation.TOP, drag, preview, mode, inset.dp)
        assertEquals(88.dp, height(DockLocation.TOP, false, null))
        assertEquals(0.dp, height(DockLocation.TOP, true, null))
        assertEquals(0.dp, height(DockLocation.TOP, true, DockLocation.BOTTOM))
        assertEquals(94.dp, height(DockLocation.BOTTOM, true, DockLocation.BOTTOM, 30))
        assertEquals(64.dp, height(DockLocation.BOTTOM, true, DockLocation.BOTTOM, 0))
        assertEquals(64.dp, height(DockLocation.TOP, false, null, mode = SystemUiMode.SYNC))
        assertEquals(0.dp, height(DockLocation.TOP, false, null, edit = false))
    }

    @Test fun playbackControlsShareClearanceEvenWhenOnlySystemBarsAreVisible() {
        assertEquals(96.dp, pdfPlaybackInset(true, true, SystemUiMode.DEFAULT, 24.dp))
        assertEquals(40.dp, pdfPlaybackInset(false, true, SystemUiMode.DEFAULT, 24.dp))
        assertEquals(40.dp, pdfPlaybackInset(true, false, SystemUiMode.SYNC, 24.dp))
        assertEquals(16.dp, pdfPlaybackInset(false, true, SystemUiMode.SYNC, 24.dp))
        assertEquals(72.dp, pdfPlaybackInset(true, true, SystemUiMode.HIDDEN, 24.dp))
        assertEquals(72.dp, pdfPlaybackInset(true, true, SystemUiMode.DEFAULT, 0.dp))
    }

    private fun bottom(
        mode: SystemUiMode = SystemUiMode.DEFAULT,
        editing: Boolean = false,
        ime: Int = 0,
        dock: DockLocation = DockLocation.BOTTOM,
        minimized: Boolean = false,
        visible: Boolean = true,
        enabled: Boolean = true,
        nav: Int = 30,
        density: Float = 2f,
    ) = pdfDragBottomPx(
        editing, ime,
        pdfDragClearancePx(Density(density), editing, nav, dock, minimized, mode, visible, enabled),
    )

    @Test fun keyboardOverridesDockOnlyInEditModeAndReleasesItOnClose() {
        assertEquals(listOf(158f, 320f, 600f, 320f, 158f),
            listOf(0, 320, 600, 320, 0).map { bottom(editing = true, ime = it) })
        assertEquals(142f, bottom(ime = 600))
        assertEquals(62f, bottom(editing = true, minimized = true))
        assertEquals(62f, bottom(editing = true, dock = DockLocation.LEFT))
        assertEquals(128f, bottom(SystemUiMode.SYNC, editing = true))
    }

    @Test fun barModesDensityAndSplitNavigation() {
        assertEquals(142f, bottom(SystemUiMode.SYNC))
        assertEquals(0f, bottom(SystemUiMode.SYNC, visible = false))
        assertEquals(0f, bottom(SystemUiMode.SYNC, enabled = false))
        assertEquals(30f, bottom(visible = false))
        assertEquals(112f, bottom(SystemUiMode.HIDDEN))
        assertEquals(112f, bottom(nav = 0))
        assertEquals(168f, bottom(nav = 0, density = 3f))
    }

    @Test fun dragZonePreservesTopPriorityAndReversesAtBottom() {
        fun delta(y: Float, screen: Float = 800f) = pdfBoxDragDelta(y, 20f, 2f, screen, 32f, 100f)
        assertEquals(-15f, delta(64f))
        assertEquals(-7.5f, delta(89f))
        assertEquals(0f, delta(114f))
        assertEquals(0f, delta(610f))
        assertEquals(7.5f, delta(635f))
        assertEquals(15f, delta(660f))
        assertEquals(-15f, delta(64f, 200f))
    }
}

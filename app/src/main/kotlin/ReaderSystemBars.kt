package io.github.fpqc.doxa

import android.view.View
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.fpqc.doxa.shared.reader.MobileReaderSystemBarIconFlags
import io.github.fpqc.doxa.shared.reader.MobileReaderSystemBarsVisibility

// MainActivity owns edge-to-edge and the transparent strips. Each reader temporarily
// controls only visibility, icon contrast and the swipe gesture for revealing hidden bars.
@Composable
internal fun ReaderSystemBarsEffect(
    window: Window?,
    view: View,
    visibility: MobileReaderSystemBarsVisibility,
    icons: MobileReaderSystemBarIconFlags,
    alwaysTransient: Boolean = false,
) {
    if (window == null) return
    val bars = remember(window, view) { ReaderBars(WindowCompat.getInsetsController(window, view)) }
    DisposableEffect(bars) {
        // Capture at effect attachment, after an outgoing split pane has relinquished control.
        bars.capture()
        onDispose { bars.restore() }
    }

    // AndroidX reapplies the activity's edge-to-edge icon style on configuration changes.
    // MainActivity handles rotation in place, so the reader may keep exactly the same colors.
    val configuration = LocalConfiguration.current
    LaunchedEffect(bars, configuration, icons) { bars.appearance(icons) }
    LaunchedEffect(bars, configuration, visibility, alwaysTransient) {
        bars.visibility(visibility, alwaysTransient)
    }
}

private class ReaderBars(private val controller: WindowInsetsControllerCompat) {
    private var lightStatus = false
    private var lightNavigation = false
    private var behavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT

    fun capture() {
        lightStatus = controller.isAppearanceLightStatusBars
        lightNavigation = controller.isAppearanceLightNavigationBars
        behavior = controller.systemBarsBehavior
    }

    fun restore() {
        controller.show(WindowInsetsCompat.Type.systemBars())
        controller.isAppearanceLightStatusBars = lightStatus
        controller.isAppearanceLightNavigationBars = lightNavigation
        controller.systemBarsBehavior = behavior
    }

    fun appearance(icons: MobileReaderSystemBarIconFlags) {
        controller.isAppearanceLightStatusBars = icons.lightStatusBarAppearance ?: lightStatus
        controller.isAppearanceLightNavigationBars = icons.lightNavigationBarAppearance ?: lightNavigation
    }

    fun visibility(bars: MobileReaderSystemBarsVisibility, alwaysTransient: Boolean) {
        val status = WindowInsetsCompat.Type.statusBars()
        val navigation = WindowInsetsCompat.Type.navigationBars()
        if (bars.statusBarsVisible) controller.show(status) else controller.hide(status)
        if (bars.navigationBarsVisible) controller.show(navigation) else controller.hide(navigation)
        if (alwaysTransient || !bars.statusBarsVisible || !bars.navigationBarsVisible) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}

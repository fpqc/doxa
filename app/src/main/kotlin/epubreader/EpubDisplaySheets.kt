package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.ReaderScreenOrientationMode
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import io.github.fpqc.doxa.ReaderScreenOrientationPicker
import io.github.fpqc.doxa.shared.ui.SharedPerceptionLinesSheet

@Composable
internal fun EpubDisplaySheets(
    prefs: EpubReaderReadingPrefsState, paginated: Boolean, sliderVisible: Boolean, toggleSlider: () -> Unit
) {
    if (prefs.showVisualOptionsSheet || prefs.showScreenOrientationSheet) {
        VisualOptionsSheet(
            orientationControls = {
                val target = remember { BringIntoViewRequester() }
                if (prefs.showScreenOrientationSheet) LaunchedEffect(target) {
                    withFrameNanos { }
                    target.bringIntoView()
                }
                ReaderPreferenceSwitch(R.string.tool_navigation_slider, sliderVisible) { if (it != sliderVisible) toggleSlider() }
                Column(Modifier.fillMaxWidth().bringIntoViewRequester(target)) {
                    Spacer(Modifier.height(24.dp))
                    Text(stringResource(R.string.visual_options_screen_orientation), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    ReaderScreenOrientationPicker(prefs.screenOrientationMode, prefs::changeScreenOrientationMode)
                }
            },
            turnAnimation = prefs.isPageTurnAnimationEnabled,
            changeTurnAnimation = prefs::changeTurnAnimation,
            systemUiMode = prefs.systemUiMode,
            onSystemUiModeChange = prefs::changeSystemUiMode,
            pageInfoMode = prefs.pageInfoMode,
            onPageInfoModeChange = prefs::changePageInfoMode,
            pageInfoPosition = prefs.pageInfoPosition,
            onPageInfoPositionChange = prefs::changePageInfoPosition,
            hideImages = prefs.hideImages,
            onHideImagesChange = prefs::changeHideImages,
            pageSpreadMode = prefs.pageSpreadMode,
            onPageSpreadModeChange = prefs::changePageSpreadMode,
            isPaginated = paginated,
            onDismiss = {
                prefs.showVisualOptionsSheet = false
                prefs.showScreenOrientationSheet = false
            }
        )
    }

    if (prefs.showPerceptionLinesSheet) {
        SharedPerceptionLinesSheet(
            settings = prefs.perceptionLines,
            onSettingsChange = prefs::changePerceptionLines,
            onDismiss = { prefs.showPerceptionLinesSheet = false },
        )
    }


}

internal val ReaderScreenOrientationMode.isLocked get() = this != ReaderScreenOrientationMode.FOLLOW_SYSTEM

internal fun ReaderScreenOrientationMode.toggled(landscape: Boolean) = when {
    isLocked -> ReaderScreenOrientationMode.FOLLOW_SYSTEM
    landscape -> ReaderScreenOrientationMode.LANDSCAPE
    else -> ReaderScreenOrientationMode.PORTRAIT
}

@Composable
internal fun ReaderGestures(
    paged: Boolean, tap: Boolean, volume: Boolean,
    setTap: (Boolean) -> Unit, setVolume: (Boolean) -> Unit, close: () -> Unit
) {
    AlertDialog(onDismissRequest = close,
        title = { Text(stringResource(R.string.reader_gestures)) },
        text = {
            Column {
                if (paged) ReaderPreferenceSwitch(R.string.menu_tap_to_turn_pages, tap, setTap)
                ReaderPreferenceSwitch(if (paged) R.string.menu_volume_button_page_turn else R.string.menu_volume_button_scrolling,
                    volume, setVolume)
            }
        },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.action_close)) } })
}

@Composable
private fun ReaderPreferenceSwitch(label: Int, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(value, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f).padding(end = 12.dp))
        Switch(value, onCheckedChange = null)
    }
}

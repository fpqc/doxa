package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.draw.rotate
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
import io.github.fpqc.doxa.shared.ui.highlightSetting
import io.github.fpqc.doxa.ReaderScreenOrientationPicker
import io.github.fpqc.doxa.shared.ui.SharedPerceptionLinesSheet

@Composable
internal fun EpubDisplaySheets(
    prefs: EpubReaderReadingPrefsState, paginated: Boolean, onClose: (() -> Unit)? = null,
    page: io.github.fpqc.doxa.shared.SharedSettingsDestination? = null,
) {
    if (page == io.github.fpqc.doxa.shared.SharedSettingsDestination.VISUAL_OPTIONS || prefs.showVisualOptionsSheet || prefs.showSpreadSettings || prefs.showScreenOrientationSheet) {
        VisualOptionsSheet(
            highlightSpread = prefs.showSpreadSettings,
            orientationControls = { expanded ->
                Column(Modifier.fillMaxWidth().highlightSetting(prefs.showScreenOrientationSheet, expanded)) {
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
                prefs.showSpreadSettings = false
                onClose?.invoke()
            }
        )
    }

    if (page == io.github.fpqc.doxa.shared.SharedSettingsDestination.PERCEPTION_LINES || prefs.showPerceptionLinesSheet) {
        SharedPerceptionLinesSheet(
            settings = prefs.perceptionLines,
            onSettingsChange = prefs::changePerceptionLines,
            onDismiss = { prefs.showPerceptionLinesSheet = false; onClose?.invoke() },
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
    val inline = io.github.fpqc.doxa.shared.ui.LocalSettingsPage.current
    val switches: @Composable () -> Unit = {
        Column {
            if (paged || inline) ReaderPreferenceSwitch(R.string.menu_tap_to_turn_pages, tap, setTap)
            ReaderPreferenceSwitch(if (paged) R.string.menu_volume_button_page_turn else R.string.menu_volume_button_scrolling,
                volume, setVolume)
            var expanded by rememberSaveable { mutableStateOf(inline) }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.epub_advanced_gestures), Modifier.weight(1f))
                Icon(Icons.Default.KeyboardArrowDown, null, Modifier.rotate(if (expanded) 180f else 0f))
            }
            if (expanded) AdvancedEbookGestures()
        }
    }
    if (inline) switches()
    else AlertDialog(onDismissRequest = close,
        title = { Text(stringResource(R.string.reader_gestures)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { switches() } },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.action_close)) } })
}

@Composable
internal fun ReaderPreferenceSwitch(label: Int, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(value, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f).padding(end = 12.dp))
        Switch(value, onCheckedChange = null)
    }
}

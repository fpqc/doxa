package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.ReaderBrightnessSheet
import io.github.fpqc.doxa.loadReaderBrightnessSettings
import io.github.fpqc.doxa.saveReaderBrightnessSettings
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.loadBookReplacementPreferences
import io.github.fpqc.doxa.saveBookReplacementPreferences
import io.github.fpqc.doxa.rememberReaderSliderVisibility
import io.github.fpqc.doxa.saveEpubRightToLeftPagination
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.shared.SharedSettingsDestination as Destination

internal fun readerModeLabel(paged: Boolean, isRightToLeftPagination: Boolean) = when {
    !paged -> R.string.menu_reading_mode_vertical
    isRightToLeftPagination -> R.string.menu_right_to_left_pagination
    else -> R.string.menu_reading_mode_paginated
}

@Composable
internal fun ReadingModePicker(
    mode: Int,
    onChangeRenderMode: (RenderMode) -> Unit,
    onSetRightToLeftPagination: (Boolean) -> Unit,
    close: () -> Unit,
) {
    ControlPicker(R.string.tool_reading_mode, mode, listOf(
        R.string.menu_reading_mode_vertical, R.string.menu_reading_mode_paginated,
        R.string.menu_right_to_left_pagination
    ), close) { choice ->
        if (choice == R.string.menu_reading_mode_vertical) onChangeRenderMode(RenderMode.VERTICAL_SCROLL)
        else {
            onSetRightToLeftPagination(choice == R.string.menu_right_to_left_pagination)
            onChangeRenderMode(RenderMode.PAGINATED)
        }
    }
}

@Composable
internal fun ReaderLookupSettings(dictTools: EpubReaderDictionaryToolsState, isProUser: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    DictionarySettingsDialog(
        isVisible = true,
        onDismiss = close,
        isProUser = isProUser,
        useOnlineDictionary = dictTools.useOnlineDictionary,
        onToggleOnlineDictionary = { newState ->
            dictTools.useOnlineDictionary = newState
            saveUseOnlineDict(context, newState)
        },
        selectedDictionaryPackageName = dictTools.selectedDictPackage,
        onSelectDictionaryPackage = { pkg ->
            dictTools.selectedDictPackage = pkg
            saveExternalDictPackage(context, pkg)
        },
        selectedTranslatePackageName = dictTools.selectedTranslatePackage,
        onSelectTranslatePackage = { pkg ->
            dictTools.selectedTranslatePackage = pkg
            saveExternalTranslatePackage(context, pkg)
        },
        selectedSearchPackageName = dictTools.selectedSearchPackage,
        onSelectSearchPackage = { pkg ->
            dictTools.selectedSearchPackage = pkg
            saveExternalSearchPackage(context, pkg)
        }
    )
}

internal val Destination.opensReaderDialog get() = when (this) {
    Destination.READER_SCREEN, Destination.READER_MODE, Destination.VISUAL_OPTIONS, Destination.GESTURES, Destination.PERCEPTION_LINES,
    Destination.DICTIONARY_APPS, Destination.TEXT_REPLACEMENTS, Destination.GLOBAL_TTS_REPLACEMENTS -> true
    else -> false
}

@Composable
internal fun ReaderSettingsDialog(
    destination: Destination,
    mode: RenderMode,
    setMode: (RenderMode) -> Unit,
    modeLocked: Boolean,
    isProUser: Boolean,
    bookId: String?,
    title: String?,
    speech: ReaderTtsReplacementPreferences,
    updateSpeech: (ReaderTtsReplacementPreferences) -> Unit,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = rememberEpubReaderReadingPrefsState(context)
    val paged = mode == RenderMode.PAGINATED
    when (destination) {
        Destination.READER_MODE -> if (modeLocked) LaunchedEffect(Unit) { close() } else ReadingModePicker(
            readerModeLabel(paged, prefs.rightToLeftPagination), setMode,
            { saveEpubRightToLeftPagination(context, it) }, close,
        )
        Destination.READER_SCREEN -> {
            var brightness by remember { mutableStateOf(loadReaderBrightnessSettings(context)) }
            var awake by remember { mutableStateOf(loadKeepScreenOn(context)) }
            ReaderBrightnessSheet(brightness, {
                brightness = it
                saveReaderBrightnessSettings(context, it)
            }, close) {
                ReaderPreferenceSwitch(R.string.menu_keep_screen_on, awake) {
                    awake = it
                    saveKeepScreenOn(context, it)
                }
            }
        }
        Destination.GESTURES -> ReaderGestures(paged, prefs.tapToNavigateEnabled, prefs.volumeScrollEnabled,
            { prefs.tapToNavigateEnabled = it; saveTapToNavigateSetting(context, it) },
            { prefs.volumeScrollEnabled = it; saveVolumeScrollSetting(context, it) }, close)
        Destination.VISUAL_OPTIONS, Destination.PERCEPTION_LINES -> {
            var slider by rememberReaderSliderVisibility(context)
            LaunchedEffect(destination) {
                prefs.showVisualOptionsSheet = destination == Destination.VISUAL_OPTIONS
                prefs.showPerceptionLinesSheet = destination == Destination.PERCEPTION_LINES
            }
            EpubDisplaySheets(prefs, paged, slider, close) { slider = !slider }
        }
        Destination.DICTIONARY_APPS -> ReaderLookupSettings(rememberEpubReaderDictionaryToolsState(context), isProUser, close)
        Destination.TEXT_REPLACEMENTS, Destination.GLOBAL_TTS_REPLACEMENTS -> {
            val text = remember { loadBookReplacementPreferences(context) }
            ReplacementsDrawer(Place.BOTTOM, bookId.orEmpty(), title, text, speech,
                { saveBookReplacementPreferences(context, it) }, {}, updateSpeech, dismiss = close,
                fromSettings = true, speechFirst = destination == Destination.GLOBAL_TTS_REPLACEMENTS)
        }
        else -> error("Unexpected reader setting $destination")
    }
}

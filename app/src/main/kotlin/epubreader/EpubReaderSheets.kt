/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.epubreader

import android.net.Uri
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.fpqc.doxa.MainViewModel
import io.github.fpqc.doxa.ReaderBrightnessSettings
import io.github.fpqc.doxa.ReaderBrightnessSheet
import io.github.fpqc.doxa.ReaderFileInfoDialogs
import io.github.fpqc.doxa.ReaderScreenState
import io.github.fpqc.doxa.TtsSettingsSheet
import io.github.fpqc.doxa.data.CustomFontEntity
import io.github.fpqc.doxa.shared.FileType
import io.github.fpqc.doxa.tts.TtsController
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState

internal enum class EpubSheet { Speech, SpeechFromTools, Brightness, FileInfo, Export, NewTab, Font, Replacements }

/** A delayed dismissal belongs to the opening that created it. For example,
 * the old tab picker may finish hiding after another sheet has opened. */
internal class EpubReaderSheets {
    private var active by mutableStateOf<Request?>(null)

    inner class Request(val sheet: EpubSheet) {
        fun dismiss() {
            if (active === this) active = null
        }
    }

    fun open(sheet: EpubSheet) {
        active = Request(sheet)
    }

    fun request(sheet: EpubSheet): Request? = active?.takeIf { it.sheet == sheet }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun Present(
        uiState: ReaderScreenState,
        viewModel: MainViewModel,
        primaryBookId: String?,
        title: String,
        annotations: AnnotationSession,
        prefs: EpubReaderReadingPrefsState,
        paginated: Boolean,
        ttsController: TtsController,
        speechState: State<TtsState>,
        brightness: ReaderBrightnessSettings,
        updateBrightness: (ReaderBrightnessSettings) -> Unit,
        dictTools: EpubReaderDictionaryToolsState,
        highlightPalette: EpubHighlightPalette,
        styles: StyleEditor,
        customFonts: List<CustomFontEntity>,
        onImportFonts: (List<Uri>) -> Unit,
        selectReaderTab: (String, (suspend () -> Unit)?) -> Unit,
    ) {
        val context = LocalContext.current
        (request(EpubSheet.Speech) ?: request(EpubSheet.SpeechFromTools))?.let { speech ->
            TtsSettingsSheet(
                isVisible = true,
                showParagraphSpeech = true,
                highlightTitle = speech.sheet == EpubSheet.SpeechFromTools,
                onDismiss = speech::dismiss,
                currentMode = prefs.currentTtsMode,
                onModeChange = { newMode ->
                    prefs.currentTtsMode = newMode
                    saveTtsMode(context, newMode.name)
                    ttsController.changeTtsMode(newMode.name)
                },
                currentSpeakerId = speechState.value.speakerId,
                onSpeakerChange = { newSpeaker ->
                    ttsController.changeSpeaker(newSpeaker)
                },
                onDeviceVoiceChanged = ttsController::changeDeviceVoice,
                bookTitle = title
            )
        }

        // The tag picker outlives file info. Export also waits for Android's
        // document result after the format picker has already closed.
        val info = request(EpubSheet.FileInfo)
        ReaderFileInfoDialogs(
            isFileInfoVisible = info != null,
            onFileInfoVisibleChange = { if (!it) info?.dismiss() },
            uiState = uiState,
            primaryBookId = primaryBookId,
            uriString = uiState.selectedEpubUri?.toString(),
            viewModel = viewModel
        )

        val export = request(EpubSheet.Export)
        EpubAnnotationExport(
            visible = export != null,
            dismiss = { export?.dismiss() },
            annotations = annotations,
            title = title,
            sourceType = {
                uiState.recentFiles.firstOrNull { it.bookId == primaryBookId }?.type
                    ?: FileType.EPUB
            },
            save = viewModel::saveAnnotationExport,
            error = { viewModel.showBanner(context.getString(it), isError = true) },
        )

        request(EpubSheet.Brightness)?.let { sheet ->
            ReaderBrightnessSheet(
                settings = brightness,
                onSettingsChange = updateBrightness,
                onDismiss = sheet::dismiss
            )
        }

        // Dictionary and display settings can nest under other editors.
        if (dictTools.showDictionarySettingsSheet) {
            ReaderLookupSettings(dictTools) { dictTools.showDictionarySettingsSheet = false }
        }

        EpubDisplaySheets(prefs, paginated)

        request(EpubSheet.NewTab)?.let { picker ->
            val newTabSheetState = rememberModalBottomSheetState()
            EpubNewTabSheet(
                uiState.rawLibraryFiles, uiState.textOpenTabIds, uiState.usePdfFileNameAsDisplayName,
                newTabSheetState, dismiss = picker::dismiss,
            ) { target ->
                selectReaderTab(target) {
                    newTabSheetState.hide()
                    picker.dismiss()
                }
            }
        }

        request(EpubSheet.Font)?.let { font ->
            EpubFontPicker(styles.format, customFonts, onImportFonts) { font.dismiss() }
        }

        if (highlightPalette.visible) {
            PaletteManagerDialog(
                currentPalette = highlightPalette.colors,
                onDismiss = highlightPalette::dismiss,
                onSave = highlightPalette::save,
            )
        }
    }
}

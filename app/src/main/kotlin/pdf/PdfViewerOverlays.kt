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

@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.afterEdit
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.AiDefinitionPopup
import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.HighlightColorPickerDialog
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.ReaderBrightnessSheet
import io.github.fpqc.doxa.ReaderFileInfoDialogs
import io.github.fpqc.doxa.ReaderScreenOrientationSheet
import io.github.fpqc.doxa.ReaderThemePanel
import io.github.fpqc.doxa.TtsSettingsSheet
import io.github.fpqc.doxa.TtsWordReplacementsSheet
import io.github.fpqc.doxa.cardTitle
import io.github.fpqc.doxa.epubreader.DictionarySettingsDialog
import io.github.fpqc.doxa.epubreader.ExternalDictionaryHelper
import io.github.fpqc.doxa.loadGlobalTextureTransparency
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.saveCustomThemes
import io.github.fpqc.doxa.saveGlobalTextureTransparency
import io.github.fpqc.doxa.saveReaderScreenOrientationMode
import io.github.fpqc.doxa.scaledToCanvasLimit
import io.github.fpqc.doxa.shared.pdf.PdfReverseColorMode
import io.github.fpqc.doxa.shared.pdf.PdfNavigationReason
import io.github.fpqc.doxa.shared.ui.SharedMobileReaderDrawer
import io.github.fpqc.doxa.shared.ui.SharedMobilePdfPasswordDialog
import io.github.fpqc.doxa.shared.ui.SharedMobilePdfPasswordLabels
import io.github.fpqc.doxa.shared.ui.SharedMobileInfoConfirmationDialog
import io.github.fpqc.doxa.shared.ui.SharedMobileExternalLinkDialog
import io.github.fpqc.doxa.shared.ui.SharedMobileDocumentFormatDialog
import kotlinx.coroutines.launch
import timber.log.Timber

@Composable
@androidx.compose.runtime.NonSkippableComposable
internal fun PdfViewerScreenOverlays(surfaceState: PdfViewerSurfaceState) {
    val bookId = surfaceState.bookId
    val context = surfaceState.context
    var showPenPlayground by surfaceState.showPenPlayground
    var globalTextureTransparency by surfaceState.globalTextureTransparency
    var excludeImages by surfaceState.excludeImages
    var reverseColorMode by surfaceState.reverseColorMode
    var currentThemeId by surfaceState.currentThemeId

    val themeMode = remember(bookId) {
        mutableStateOf(loadPdfThemeIsLocal(context, bookId))
    }
    LaunchedEffect(bookId) {
        val local = loadPdfThemeIsLocal(context, bookId)
        themeMode.value = local
        if (local) {
            loadPdfLocalThemeId(context, bookId)?.let { currentThemeId = it }
            loadPdfLocalTextureTransparency(context, bookId)?.let { globalTextureTransparency = it }
            loadPdfLocalReverseColorMode(context, bookId)?.let {
                reverseColorMode = io.github.fpqc.doxa.shared.pdf.PdfReverseColorMode.fromId(it)
            }
            loadPdfLocalExcludeImages(context, bookId)?.let { excludeImages = it }
        } else {
            currentThemeId = loadPdfThemeId(context)
            globalTextureTransparency = io.github.fpqc.doxa.loadGlobalTextureTransparency(context)
            reverseColorMode = io.github.fpqc.doxa.loadPdfReverseColorMode(context)
            excludeImages = io.github.fpqc.doxa.loadExcludeImages(context)
        }
    }

    // Preserve the stacking order of the drawer content, panels and dialogs.
    PdfReaderDrawer(surfaceState)
    PdfSummaryAndSpeechPrompts(surfaceState)
    PdfPanelPreview(surfaceState)
    PdfDocumentPrompts(surfaceState)
    PdfNewTabPicker(surfaceState)

    if (showPenPlayground) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.6f))
                .clickable { showPenPlayground = false },
            contentAlignment = Alignment.Center
        ) { PenPlayground(onClose = { showPenPlayground = false }) }
    }

    PdfLanguageTools(surfaceState)
    PdfHighlightSheets(surfaceState)
    PdfThemeSheet(surfaceState, themeMode)
    PdfExternalLinkPrompt(surfaceState)
    PdfSaveAndSharePrompts(surfaceState)
    PdfDisplayAndToolSheets(surfaceState)
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun PdfReaderDrawer(surfaceState: PdfViewerSurfaceState) {
    val activeTheme = surfaceState.activeTheme.value
    val drawerState = surfaceState.drawerState
    val context = surfaceState.context
    val totalDisplayPages = surfaceState.totalDisplayPages
    val coroutineScope = surfaceState.coroutineScope
    val openTabs = surfaceState.openTabs
    val activeTabBookId = surfaceState.activeTabBookId
    val viewModel = surfaceState.viewModel
    val saveAllData = surfaceState.saveAllData
    val currentPage = surfaceState.currentPage
    val uiState = surfaceState.uiState
    val currentBookId by surfaceState.currentBookId
    val onNavigateBack = surfaceState.onNavigateBack
    val activeDocumentRenderKey = surfaceState.activeDocumentRenderKey
    val pdfDocument by surfaceState.pdfDocument
    val displayMode by surfaceState.displayMode
    val onHighlightDelete = surfaceState.onHighlightDelete
    val onNoteRequested = surfaceState.onNoteRequested
    var bookmarks by surfaceState.bookmarks
    val virtualPages by surfaceState.virtualPages
    val persistBookmarksNow = surfaceState.persistBookmarksNow
    val globalTextureTransparency by surfaceState.globalTextureTransparency
    val excludeImages by surfaceState.excludeImages
    val reverseColorMode by surfaceState.reverseColorMode
    val customHighlightColors by surfaceState.customHighlightColors
    val visibleUserHighlights = surfaceState.visibleUserHighlights
    var showNewTabSheet by surfaceState.showNewTabSheet
    val tabStateMap = surfaceState.tabStateMap
    val canShowPdfTabs = surfaceState.canShowPdfTabs
    val flatTableOfContents by surfaceState.flatTableOfContents
    val navigateToPdfPage = surfaceState.navigateToPdfPage
    var showTopTabStrip by surfaceState.showTopTabStrip

    SharedMobileReaderDrawer(
        drawerState = drawerState, gesturesEnabled = drawerState.isOpen, drawerContent = {
            ModalDrawerSheet(modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
                PdfNavigationDrawerContent(
                    pdfDocument = pdfDocument,
                    documentKey = activeDocumentRenderKey,
                    flatTableOfContents = flatTableOfContents,
                    bookmarks = bookmarks,
                    userHighlights = visibleUserHighlights,
                    currentPage = currentPage,
                    totalPages = totalDisplayPages,
                    displayMode = displayMode,
                    spreadSettings = surfaceState.pdfSpreadSettings,
                    virtualPages = virtualPages,
                    isDrawerOpen = drawerState.isOpen,
                    isTabsEnabled = canShowPdfTabs,
                    openTabs = openTabs,
                    activeTabBookId = activeTabBookId,
                    usePdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
                    isTopTabStripVisible = showTopTabStrip,
                    reverseColorMode = if (activeTheme.id == "reverse") reverseColorMode else PdfReverseColorMode.RGB,
                    excludeImages = excludeImages,
                    activeTheme = activeTheme,
                    activeTextureAlpha = 1f - globalTextureTransparency,
                    customHighlightColors = customHighlightColors,
                    onPageSelected = { targetPage ->
                        val targetDisplayPage = virtualPages.indexOfFirst {
                            it is VirtualPage.PdfPage && it.pdfIndex == targetPage
                        }.takeIf { it >= 0 } ?: targetPage
                        navigateToPdfPage(targetDisplayPage, PdfNavigationReason.TABLE_OF_CONTENTS)
                    },
                    onDisplayPageSelected = { targetPage ->
                        navigateToPdfPage(targetPage, PdfNavigationReason.TABLE_OF_CONTENTS)
                    },
                    onTabSelected = { tabBookId ->
                        coroutineScope.launch {
                            currentBookId?.let { tabStateMap[it] = currentPage }
                            saveAllData(true).join()
                            viewModel.switchTab(tabBookId)
                        }
                    },
                    onTabClosed = { tabBookId ->
                        coroutineScope.launch {
                            val isSelected = tabBookId == activeTabBookId
                            if (isSelected) saveAllData(true).join()
                            viewModel.closeTab(tabBookId)
                            if (isSelected && openTabs.size == 1) {
                                onNavigateBack()
                            }
                        }
                    },
                    onNewTabClick = {
                        coroutineScope.launch {
                            drawerState.close()
                            showNewTabSheet = true
                        }
                    },
                    onTopTabStripVisibilityChange = { isVisible ->
                        showTopTabStrip = isVisible
                        savePdfTopTabStripVisible(context, isVisible)
                    },
                    onRenameBookmark = { bookmarkToRename, newTitle ->
                        if (newTitle.isNotBlank()) {
                            val updatedBookmark = bookmarkToRename.copy(title = newTitle, identity = bookmarkToRename.identity.afterEdit())
                            val updatedBookmarks = (bookmarks - bookmarkToRename) + updatedBookmark
                            bookmarks = updatedBookmarks
                            currentBookId?.let {
                                surfaceState.bookmarkCache[it] = updatedBookmarks
                                surfaceState.bookmarkDirtyBookIds.add(it)
                            }
                            persistBookmarksNow(updatedBookmarks)
                        }
                    },
                    onDeleteBookmark = { bookmarkToDelete ->
                        bookmarkToDelete.identity?.itemId?.let { item ->
                            currentBookId?.let { viewModel?.sftp?.client?.reading?.deleted(it, listOf(item)) }
                        }
                        val updatedBookmarks = bookmarks - bookmarkToDelete
                        bookmarks = updatedBookmarks
                        currentBookId?.let {
                            surfaceState.bookmarkCache[it] = updatedBookmarks
                            surfaceState.bookmarkDirtyBookIds.add(it)
                        }
                        persistBookmarksNow(updatedBookmarks)
                    },
                    onDeleteHighlight = { highlightToDelete ->
                        onHighlightDelete(highlightToDelete.id)
                    },
                    onNoteRequested = onNoteRequested,
                    onCloseDrawer = {
                        coroutineScope.launch { drawerState.close() }
                    }
                )
            }
        }) {
        PdfViewerReaderSurface(
            surfaceState,
            onSelectionPaletteChanged = { palette, isHighlighter ->
                if (isHighlighter) {
                    surfaceState.annotationSettingsRepo.updateHighlighterPalette(palette)
                } else {
                    surfaceState.annotationSettingsRepo.updatePenPalette(palette)
                }
            },
        )
    }
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun PdfSummaryAndSpeechPrompts(surfaceState: PdfViewerSurfaceState) {
    val bookId = surfaceState.bookId
    val isTtsSessionActive = surfaceState.speech.sessionActive
    val currentPage = surfaceState.currentPage
    val pdfDocument by surfaceState.pdfDocument
    val virtualPages by surfaceState.virtualPages
    var showAiHubSheet by surfaceState.showAiHubSheet
    var showPermissionRationaleDialog by surfaceState.showPermissionRationaleDialog
    val effectiveReaderBookTitle = surfaceState.effectiveReaderBookTitle
    val requestNotificationPermission = surfaceState.requestNotificationPermission
    val startTtsForOverlay = surfaceState.startTtsForOverlay

    // A ready renderer can precede the layout that maps display pages to the original PDF.
    val layoutBook by surfaceState.loadedPageLayoutBookId
    val documentReady by surfaceState.isDocumentReady
    PdfSummaryOverlay(
        visible = showAiHubSheet,
        bookId = bookId,
        bookTitle = effectiveReaderBookTitle,
        document = pdfDocument.takeIf { documentReady && layoutBook == bookId },
        displayPage = currentPage,
        layout = virtualPages,
        isMainTtsActive = isTtsSessionActive,
        onDismiss = { showAiHubSheet = false },
    )

    if (showPermissionRationaleDialog) {
        SharedMobileInfoConfirmationDialog(
            title = stringResource(R.string.dialog_permission_required),
            body = stringResource(R.string.dialog_permission_notification_desc),
            confirmLabel = stringResource(R.string.action_continue),
            dismissLabel = stringResource(R.string.action_not_now),
            icon = null,
            onConfirm = {
                showPermissionRationaleDialog = false
                requestNotificationPermission()
            },
            onDismiss = {
                showPermissionRationaleDialog = false
                startTtsForOverlay()
            },
        )
    }
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun PdfPanelPreview(surfaceState: PdfViewerSurfaceState) {
    var poppedUpPanelBitmap by surfaceState.poppedUpPanelBitmap

    if (poppedUpPanelBitmap != null) {
        val sourcePanelBitmap = poppedUpPanelBitmap
        val displayPanelBitmap = remember(sourcePanelBitmap) {
            sourcePanelBitmap?.scaledToCanvasLimit()
        }
        DisposableEffect(sourcePanelBitmap, displayPanelBitmap) {
            onDispose {
                if (displayPanelBitmap != null && displayPanelBitmap !== sourcePanelBitmap && !displayPanelBitmap.isRecycled) {
                    displayPanelBitmap.recycle()
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.85f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    poppedUpPanelBitmap?.recycle()
                    poppedUpPanelBitmap = null
                },
            contentAlignment = Alignment.Center
        ) {
            displayPanelBitmap?.takeUnless { it.isRecycled }?.let { panelBitmap ->
                Image(
                    bitmap = panelBitmap.asImageBitmap(),
                    contentDescription = stringResource(R.string.content_desc_annotated_page),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Fit
                )
            }

            IconButton(
                onClick = {
                    poppedUpPanelBitmap?.recycle()
                    poppedUpPanelBitmap = null
                },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(24.dp)
                    .background(Color.Black.copy(alpha = 0.6f), CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.content_desc_close_image),
                    tint = Color.White
                )
            }
        }
    }
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun PdfDocumentPrompts(surfaceState: PdfViewerSurfaceState) {
    val ownsPaneGlobals = surfaceState.ownsPaneGlobals
    val context = surfaceState.context
    val viewModel = surfaceState.viewModel
    val onNavigateBack = surfaceState.onNavigateBack
    var showBubbleZoomDownloadDialog by surfaceState.showBubbleZoomDownloadDialog
    var documentPassword by surfaceState.documentPassword
    val isPasswordError by surfaceState.isPasswordError
    val showPasswordDialog by surfaceState.showPasswordDialog

    if (ownsPaneGlobals && showPasswordDialog) {
        SharedMobilePdfPasswordDialog(
            labels = SharedMobilePdfPasswordLabels(
                title = stringResource(R.string.title_password_protected),
                description = stringResource(R.string.desc_password_protected),
                password = stringResource(R.string.password),
                incorrectPassword = stringResource(R.string.error_incorrect_password),
                showPassword = stringResource(R.string.content_desc_show_password),
                hidePassword = stringResource(R.string.content_desc_hide_password),
                open = stringResource(R.string.action_open),
                cancel = stringResource(R.string.action_cancel),
            ),
            isError = isPasswordError,
            onDismiss = { onNavigateBack() },
            onConfirm = { password -> documentPassword = password })
    }

    if (showBubbleZoomDownloadDialog) {
        SharedMobileInfoConfirmationDialog(
            title = stringResource(R.string.dialog_download_bubble_zoom_model),
            body = stringResource(R.string.dialog_download_bubble_zoom_model_desc),
            confirmLabel = stringResource(R.string.action_download),
            dismissLabel = stringResource(R.string.action_cancel),
            onConfirm = {
                showBubbleZoomDownloadDialog = false
                viewModel.comics.downloadSpeechBubbleModel(context)
            },
            onDismiss = { showBubbleZoomDownloadDialog = false },
        )
    }
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun PdfNewTabPicker(surfaceState: PdfViewerSurfaceState) {
    val coroutineScope = surfaceState.coroutineScope
    val openTabs = surfaceState.openTabs
    val viewModel = surfaceState.viewModel
    val saveAllData = surfaceState.saveAllData
    val currentPage = surfaceState.currentPage
    val uiState = surfaceState.uiState
    val currentBookId by surfaceState.currentBookId
    var showNewTabSheet by surfaceState.showNewTabSheet
    val tabStateMap = surfaceState.tabStateMap
    val sheetState = surfaceState.sheetState

    if (showNewTabSheet) {
        ModalBottomSheet(
            onDismissRequest = { showNewTabSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            val pdfFiles = remember(uiState.rawLibraryFiles, openTabs) {
                val openIds = openTabs.mapTo(hashSetOf()) { it.bookId }
                uiState.rawLibraryFiles
                    .filter { it.type == FileType.PDF && it.bookId !in openIds }
                    .sortedByDescending { it.timestamp }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            ) {
                Text(
                    text = stringResource(R.string.title_add_pdf_to_tab),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(16.dp)
                )
                if (pdfFiles.isEmpty()) {
                    Text(
                        stringResource(R.string.msg_no_other_pdfs_found),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        items(pdfFiles, key = { it.bookId }) { file ->
                            ListItem(
                                headlineContent = {
                                    Text(
                                        file.cardTitle(uiState.usePdfFileNameAsDisplayName),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                supportingContent = { file.author?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                                modifier = Modifier.clickable {
                                    coroutineScope.launch {
                                        sheetState.hide()
                                        showNewTabSheet = false
                                        currentBookId?.let { tabStateMap[it] = currentPage }
                                        saveAllData(true).join()
                                        viewModel.switchTab(file.bookId)
                                    }
                                }
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun PdfLanguageTools(surfaceState: PdfViewerSurfaceState) {
    val bookId = surfaceState.bookId
    val ttsController = surfaceState.ttsController
    val context = surfaceState.context
    val isTtsSessionActive = surfaceState.speech.sessionActive
    var useOnlineDictionary by surfaceState.useOnlineDictionary
    var showTtsSettingsSheet by surfaceState.showTtsSettingsSheet
    var showTtsReplacementsSheet by surfaceState.showTtsReplacementsSheet
    var showDictionarySettingsSheet by surfaceState.showDictionarySettingsSheet
    var currentTtsMode by surfaceState.currentTtsMode
    val effectiveReaderBookTitle = surfaceState.effectiveReaderBookTitle
    var selectedDictPackage by surfaceState.selectedDictPackage
    var selectedSearchPackage by surfaceState.selectedSearchPackage
    var selectedTranslatePackage by surfaceState.selectedTranslatePackage
    val ttsReplacementPreferences by surfaceState.ttsReplacementPreferences
    val updateTtsReplacementPreferences = surfaceState.updateTtsReplacementPreferences

    val definition = surfaceState.definition
    definition.word?.let { text ->
        AiDefinitionPopup(
            word = text,
            result = definition.result,
            isLoading = definition.loading,
            onDismiss = definition::dismiss,
            isMainTtsActive = isTtsSessionActive,
            onOpenExternalDictionary = {
                if (!selectedDictPackage.isNullOrEmpty()) {
                    ExternalDictionaryHelper.launchDictionary(context, selectedDictPackage!!, text)
                } else {
                    Toast.makeText(context, context.getString(R.string.toast_select_offline_dict_first), Toast.LENGTH_SHORT).show()
                    showDictionarySettingsSheet = true
                }
            },
        )
    }
    if (showTtsSettingsSheet) {
        TtsSettingsSheet(
            isVisible = true,
            onDismiss = { showTtsSettingsSheet = false },
            currentMode = currentTtsMode,
            onModeChange = { newMode ->
                currentTtsMode = newMode
                saveTtsMode(context, newMode)
                ttsController.changeTtsMode(newMode.name)
            },
            currentSpeakerId = surfaceState.speech.speakerId,
            onSpeakerChange = { newSpeaker ->
                ttsController.changeSpeaker(newSpeaker)
            },
            onDeviceVoiceChanged = ttsController::changeDeviceVoice,
            bookTitle = effectiveReaderBookTitle
        )
    }

    TtsWordReplacementsSheet(
        isVisible = showTtsReplacementsSheet,
        bookId = bookId,
        bookTitle = effectiveReaderBookTitle,
        preferences = ttsReplacementPreferences,
        onPreferencesChange = updateTtsReplacementPreferences,
        onDismiss = { showTtsReplacementsSheet = false },
    )

    if (showDictionarySettingsSheet) {
        DictionarySettingsDialog(
            isVisible = true,
            onDismiss = { showDictionarySettingsSheet = false },
            useOnlineDictionary = useOnlineDictionary,
            onToggleOnlineDictionary = { newState ->
                useOnlineDictionary = newState
                saveUseOnlineDict(context, newState)
            },
            selectedDictionaryPackageName = selectedDictPackage,
            onSelectDictionaryPackage = { pkg ->
                selectedDictPackage = pkg
                saveExternalDictPackage(context, pkg)
            },
            selectedTranslatePackageName = selectedTranslatePackage,
            onSelectTranslatePackage = { pkg ->
                selectedTranslatePackage = pkg
                saveExternalTranslatePackage(context, pkg)
            },
            selectedSearchPackageName = selectedSearchPackage,
            onSelectSearchPackage = { pkg ->
                selectedSearchPackage = pkg
                saveExternalSearchPackage(context, pkg)
            }
        )
    }
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun PdfHighlightSheets(surfaceState: PdfViewerSurfaceState) {
    val activeTheme = surfaceState.activeTheme.value
    val context = surfaceState.context
    val onDictionaryLookupStable = surfaceState.onDictionaryLookupStable
    val onTranslateTextStable = surfaceState.onTranslateTextStable
    val onSearchTextStable = surfaceState.onSearchTextStable
    val onHighlightUpdate = surfaceState.onHighlightUpdate
    val onHighlightDelete = surfaceState.onHighlightDelete
    var customHighlightColors by surfaceState.customHighlightColors
    var highlightColorPickerInitialSlot by surfaceState.highlightColorPickerInitialSlot
    var showHighlightColorPicker by surfaceState.showHighlightColorPicker
    var highlightToNoteId by surfaceState.highlightToNoteId
    val clipboardManager = surfaceState.clipboardManager
    val userHighlights = surfaceState.userHighlights

    if (highlightToNoteId != null) {
        val targetHighlight = userHighlights.find { it.id == highlightToNoteId }
        if (targetHighlight != null) {
            val effectiveBg = if (activeTheme.backgroundColor == Color.Unspecified) MaterialTheme.colorScheme.surface else activeTheme.backgroundColor
            val effectiveText = if (activeTheme.textColor == Color.Unspecified) MaterialTheme.colorScheme.onSurface else activeTheme.textColor

            PdfAnnotationBottomSheet(
                highlight = targetHighlight,
                effectiveBg = effectiveBg,
                effectiveText = effectiveText,
                customHighlightColors = customHighlightColors,
                onPaletteClick = {
                    highlightColorPickerInitialSlot = targetHighlight.color
                    showHighlightColorPicker = true
                },
                onColorChange = { newColor ->
                    onHighlightUpdate(
                        targetHighlight.id,
                        newColor,
                        targetHighlight.style
                    )
                },
                onStyleChange = { newStyle ->
                    onHighlightUpdate(
                        targetHighlight.id,
                        targetHighlight.color,
                        newStyle
                    )
                },
                onDismiss = { highlightToNoteId = null },
                onSave = { noteText, comments ->
                    // Persist only. The sheet autosaves the draft through this callback and closes
                    // itself via `onDismiss`, so clearing `highlightToNoteId` here would dismiss the
                    // editor on the first autosave.
                    val index = userHighlights.indexOfFirst { it.id == targetHighlight.id }
                    if (index != -1) {
                        userHighlights[index] =
                            userHighlights[index].copy(
                                identity = userHighlights[index].identity.afterEdit(),
                                note = noteText.takeIf { it.isNotBlank() },
                                comments = comments
                            )
                    }
                },
                onDelete = {
                    onHighlightDelete(targetHighlight.id)
                    highlightToNoteId = null
                },
                onCopy = {
                    clipboardManager.setText(
                        androidx.compose.ui.text.AnnotatedString(
                            targetHighlight.text
                        )
                    )
                    highlightToNoteId = null
                },
                onDictionary = {
                    onDictionaryLookupStable(targetHighlight.text)
                    highlightToNoteId = null
                },
                onTranslate = {
                    onTranslateTextStable(targetHighlight.text)
                    highlightToNoteId = null
                },
                onSearch = {
                    onSearchTextStable(targetHighlight.text)
                    highlightToNoteId = null
                }
            )
        } else {
            highlightToNoteId = null
        }
    }

    if (showHighlightColorPicker) {
        HighlightColorPickerDialog(
            initialColors = customHighlightColors,
            initialSelection = highlightColorPickerInitialSlot,
            onDismiss = { showHighlightColorPicker = false },
            onSave = { newColors ->
                customHighlightColors = newColors
                saveCustomHighlightColors(context, newColors)
                showHighlightColorPicker = false
            }
        )
    }
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun PdfThemeSheet(surfaceState: PdfViewerSurfaceState, themeMode: MutableState<Boolean>) {
    val bookId = surfaceState.bookId
    val context = surfaceState.context
    var globalTextureTransparency by surfaceState.globalTextureTransparency
    var excludeImages by surfaceState.excludeImages
    var reverseColorMode by surfaceState.reverseColorMode
    var showThemePanel by surfaceState.showThemePanel
    var currentThemeId by surfaceState.currentThemeId
    var customThemes by surfaceState.customThemes

    var isPdfThemeLocal by themeMode
    if (showThemePanel) {
        ReaderThemePanel(
            isVisible = true,
            currentThemeId = currentThemeId,
            excludeImages = excludeImages,
            reverseColorMode = reverseColorMode,
            onExcludeImagesChange = {
                excludeImages = it
                if (isPdfThemeLocal) {
                    savePdfLocalExcludeImages(context, bookId, it)
                } else {
                    io.github.fpqc.doxa.saveExcludeImages(context, it)
                }
            },
            onReverseColorModeChange = {
                reverseColorMode = it
                if (isPdfThemeLocal) {
                    savePdfLocalReverseColorMode(context, bookId, it.id)
                } else {
                    io.github.fpqc.doxa.savePdfReverseColorMode(context, it)
                }
            },
            showReverseColorOption = true,
            showExcludeImagesOption = true,
            builtInThemes = PdfBuiltInThemes,
            globalTextureTransparency = globalTextureTransparency,
            onGlobalTextureTransparencyChange = {
                globalTextureTransparency = it
                if (isPdfThemeLocal) {
                    savePdfLocalTextureTransparency(context, bookId, it)
                } else {
                    saveGlobalTextureTransparency(context, it)
                }
            },
            onThemeSelected = {
                currentThemeId = it
                if (isPdfThemeLocal) {
                    savePdfLocalThemeId(context, bookId, it)
                } else {
                    savePdfThemeId(context, it)
                }
                showThemePanel = false
            },
            onDismiss = { showThemePanel = false },
            customThemes = customThemes,
            onCustomThemesUpdated = {
                customThemes = it
                saveCustomThemes(context, it)
            },
            isLocalMode = isPdfThemeLocal,
            onLocalModeChange = {
                if (it != isPdfThemeLocal) {
                    if (it) {
                        if (loadPdfLocalThemeId(context, bookId) == null) {
                            savePdfLocalThemeId(context, bookId, currentThemeId)
                        } else {
                            currentThemeId = loadPdfLocalThemeId(context, bookId) ?: currentThemeId
                        }
                        if (loadPdfLocalTextureTransparency(context, bookId) == null) {
                            savePdfLocalTextureTransparency(context, bookId, globalTextureTransparency)
                        } else {
                            globalTextureTransparency = loadPdfLocalTextureTransparency(context, bookId) ?: globalTextureTransparency
                        }
                        if (loadPdfLocalReverseColorMode(context, bookId) == null) {
                            savePdfLocalReverseColorMode(context, bookId, reverseColorMode.id)
                        } else {
                            reverseColorMode = io.github.fpqc.doxa.shared.pdf.PdfReverseColorMode.fromId(
                                loadPdfLocalReverseColorMode(context, bookId)
                            )
                        }
                        if (loadPdfLocalExcludeImages(context, bookId) == null) {
                            savePdfLocalExcludeImages(context, bookId, excludeImages)
                        } else {
                            excludeImages = loadPdfLocalExcludeImages(context, bookId) ?: excludeImages
                        }
                    } else {
                        currentThemeId = loadPdfThemeId(context)
                        globalTextureTransparency = io.github.fpqc.doxa.loadGlobalTextureTransparency(context)
                        reverseColorMode = io.github.fpqc.doxa.loadPdfReverseColorMode(context)
                        excludeImages = io.github.fpqc.doxa.loadExcludeImages(context)
                    }
                    isPdfThemeLocal = it
                    savePdfThemeIsLocal(context, bookId, it)
                }
            },
            localLabel = stringResource(R.string.theme_local),
            globalLabel = stringResource(R.string.theme_global),
            localDescription = stringResource(R.string.auto_scroll_saved_for_file),
            globalDescription = stringResource(R.string.auto_scroll_applies_all_files),
            selectModeLabel = stringResource(R.string.content_desc_select_mode)
        )
    }
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun PdfExternalLinkPrompt(surfaceState: PdfViewerSurfaceState) {
    var clickedLinkUrl by surfaceState.clickedLinkUrl
    val clipboardManager = surfaceState.clipboardManager
    val uriHandler = surfaceState.uriHandler

    if (clickedLinkUrl != null) {
        val url = clickedLinkUrl!!
        SharedMobileExternalLinkDialog(
            title = stringResource(R.string.dialog_external_link_title),
            warning = stringResource(R.string.desc_external_link_warning, url),
            visitLabel = stringResource(R.string.action_visit),
            copyLabel = stringResource(R.string.action_copy),
            cancelLabel = stringResource(R.string.action_cancel),
            onVisit = {
                try {
                    uriHandler.openUri(url)
                } catch (e: Exception) {
                    Timber.e(e, "Failed to open URI")
                }
                clickedLinkUrl = null
            },
            onCopy = {
                clipboardManager.setText(AnnotatedString(url))
                clickedLinkUrl = null
            },
            onDismiss = { clickedLinkUrl = null },
        )
    }
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun PdfSaveAndSharePrompts(surfaceState: PdfViewerSurfaceState) {
    var showSaveDialog by surfaceState.showSaveDialog
    var showShareDialog by surfaceState.showShareDialog
    var pendingSaveMode by surfaceState.pendingSaveMode
    val isShareLoading by surfaceState.isShareLoading
    val launchAnnotatedSaveCopy = surfaceState.launchAnnotatedSaveCopy
    val launchOriginalSaveCopy = surfaceState.launchOriginalSaveCopy
    val shareAnnotatedPdf = surfaceState.shareAnnotatedPdf
    val shareOriginalPdf = surfaceState.shareOriginalPdf

    if (showSaveDialog) {
        SharedMobileDocumentFormatDialog(
            title = stringResource(R.string.title_save_to_device),
            description = stringResource(R.string.pdf_copy_description),
            annotatedLabel = stringResource(R.string.pdf_edited_copy),
            originalLabel = stringResource(R.string.action_original),
            cancelLabel = stringResource(R.string.action_cancel),
            onAnnotated = {
                showSaveDialog = false
                launchAnnotatedSaveCopy()
            },
            onOriginal = {
                showSaveDialog = false
                launchOriginalSaveCopy()
            },
            onDismiss = {
                showSaveDialog = false
                pendingSaveMode = null
            },
        )
    }

    if (showShareDialog) {
        SharedMobileDocumentFormatDialog(
            title = stringResource(R.string.share_chooser_title),
            description = stringResource(R.string.pdf_copy_description),
            annotatedLabel = stringResource(R.string.pdf_edited_copy),
            originalLabel = stringResource(R.string.action_original),
            cancelLabel = stringResource(R.string.action_cancel),
            onAnnotated = {
                showShareDialog = false
                shareAnnotatedPdf()
            },
            onOriginal = {
                showShareDialog = false
                shareOriginalPdf()
            },
            onDismiss = { showShareDialog = false },
        )
    }

    if (isShareLoading) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(enabled = false) {}, contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(32.dp), strokeWidth = 3.dp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.msg_preparing_pdf),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
        }
    }
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun PdfDisplayAndToolSheets(surfaceState: PdfViewerSurfaceState) {
    val context = surfaceState.context
    val hiddenTools = surfaceState.hiddenTools
    val toolOrder = surfaceState.toolOrder
    val bottomTools = surfaceState.bottomTools
    val activeTabBookId = surfaceState.activeTabBookId
    val viewModel = surfaceState.viewModel
    val currentPage = surfaceState.currentPage
    val uiState = surfaceState.uiState
    val effectivePdfUri = surfaceState.effectivePdfUri
    val currentBookId by surfaceState.currentBookId
    val displayMode by surfaceState.displayMode
    var showVerticalPageGap by surfaceState.showVerticalPageGap
    var showPageNumberOverlay by surfaceState.showPageNumberOverlay
    var systemUiMode by surfaceState.systemUiMode
    var showVisualOptionsSheet by surfaceState.showVisualOptionsSheet
    var showBrightnessSheet by surfaceState.showBrightnessSheet
    var showScreenOrientationSheet by surfaceState.showScreenOrientationSheet
    var showFileInfoDialog by surfaceState.showFileInfoDialog
    var showCustomizeToolsSheet by surfaceState.showCustomizeToolsSheet
    val onUpdateBottomTools = surfaceState.onUpdateBottomTools
    val onUpdateHiddenTools = surfaceState.onUpdateHiddenTools
    val onUpdateToolOrder = surfaceState.onUpdateToolOrder
    var pdfFirstPageStandaloneInSpread by surfaceState.pdfFirstPageStandaloneInSpread
    var pdfPageSpreadMode by surfaceState.pdfPageSpreadMode
    var pendingPaginationSpreadRestorePage by surfaceState.pendingPaginationSpreadRestorePage
    val readerBrightnessSettings by surfaceState.readerBrightnessSettings
    var screenOrientationMode by surfaceState.screenOrientationMode
    val selectedBookIdForPane = surfaceState.selectedBookIdForPane
    var isTopToolbarEnabled by surfaceState.isTopToolbarEnabled
    var isBottomToolbarEnabled by surfaceState.isBottomToolbarEnabled
    val updateReaderBrightness = surfaceState.updateReaderBrightness

    if (showBrightnessSheet) {
        ReaderBrightnessSheet(
            settings = readerBrightnessSettings,
            onSettingsChange = updateReaderBrightness,
            onDismiss = { showBrightnessSheet = false }
        )
    }

    if (showVisualOptionsSheet) {
        PdfVisualOptionsSheet(
            displayMode = displayMode,
            systemUiMode = systemUiMode,
            pageSpreadMode = pdfPageSpreadMode,
            firstPageStandaloneInSpread = pdfFirstPageStandaloneInSpread,
            showVerticalPageGap = showVerticalPageGap,
            showPageNumberOverlay = showPageNumberOverlay,
            showTopToolbar = isTopToolbarEnabled,
            showBottomToolbar = isBottomToolbarEnabled,
            onPageSpreadModeChange = { mode ->
                pendingPaginationSpreadRestorePage = currentPage
                pdfPageSpreadMode = mode
                savePdfPageSpreadMode(context, mode)
            },
            onFirstPageStandaloneInSpreadChange = { enabled ->
                pendingPaginationSpreadRestorePage = currentPage
                pdfFirstPageStandaloneInSpread = enabled
                savePdfFirstPageStandaloneInSpread(context, enabled)
            },
            onSystemUiModeChange = { mode ->
                systemUiMode = mode
                savePdfSystemUiMode(context, mode)
            },
            onShowVerticalPageGapChange = { isVisible ->
                showVerticalPageGap = isVisible
                savePdfVerticalPageGapVisible(context, isVisible)
            },
            onShowPageNumberOverlayChange = { isVisible ->
                showPageNumberOverlay = isVisible
                savePdfPageNumberOverlayVisible(context, isVisible)
            },
            onShowTopToolbarChange = { isVisible ->
                isTopToolbarEnabled = isVisible
                savePdfTopToolbarVisible(context, isVisible)
            },
            onShowBottomToolbarChange = { isVisible ->
                isBottomToolbarEnabled = isVisible
                savePdfBottomToolbarVisible(context, isVisible)
            },
            onDismiss = { showVisualOptionsSheet = false }
        )
    }
    if (showScreenOrientationSheet) {
        ReaderScreenOrientationSheet(
            selectedMode = screenOrientationMode,
            onModeSelected = { mode ->
                screenOrientationMode = mode
                saveReaderScreenOrientationMode(context, mode)
            },
            onDismiss = { showScreenOrientationSheet = false }
        )
    }
    ReaderFileInfoDialogs(
        isFileInfoVisible = showFileInfoDialog,
        onFileInfoVisibleChange = { showFileInfoDialog = it },
        uiState = uiState,
        primaryBookId = selectedBookIdForPane,
        secondaryBookId = currentBookId ?: activeTabBookId,
        uriString = effectivePdfUri.toString(),
        viewModel = viewModel
    )
    if (showCustomizeToolsSheet) {
        PdfCustomizeToolsSheet(
            hiddenTools = hiddenTools,
            toolOrder = toolOrder,
            bottomTools = bottomTools,
            onUpdate = onUpdateHiddenTools,
            onOrderUpdate = onUpdateToolOrder,
            onPlacementUpdate = onUpdateBottomTools,
            onDismiss = { showCustomizeToolsSheet = false }
        )
    }
}

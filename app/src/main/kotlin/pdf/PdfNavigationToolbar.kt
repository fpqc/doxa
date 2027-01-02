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

package io.github.fpqc.doxa.pdf

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.epubreader.savePageTurnAnimationSetting
import io.github.fpqc.doxa.epubreader.saveTapToNavigateSetting
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.readerSliderToggleState
import io.github.fpqc.doxa.savePdfRightToLeftPagination
import io.github.fpqc.doxa.shared.ui.animatedPadding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

@Composable
@androidx.compose.runtime.NonSkippableComposable
internal fun androidx.compose.foundation.layout.BoxWithConstraintsScope.PdfNavigationToolbar(
    surfaceState: PdfViewerSurfaceState,
    showTopBar: Boolean,
    topInset: State<Dp>,
) = with(surfaceState) {
    val statusBarHeightDp = surfaceState.statusBarHeightDp.value
    val isPdfTabStripVisible = surfaceState.isPdfTabStripVisible.value
    val isLoadingDocument by surfaceState.isLoadingDocument
    val errorMessage by surfaceState.errorMessage
    val totalPages by surfaceState.totalPages
    var displayMode by surfaceState.displayMode
    val systemUiMode by surfaceState.systemUiMode
    var showNewTabSheet by surfaceState.showNewTabSheet

    PdfTopBar(
        modifier = Modifier.align(Alignment.TopCenter),
        showStandardBars = showTopBar,
        systemUiMode = systemUiMode,
        statusBarHeightDp = if (isSplitPane) 0.dp else statusBarHeightDp,
        searchState = searchState,
        focusRequester = focusRequester,
        onCloseSearch = {
            searchState.isSearchActive = false
            searchState.onQueryChange("")
            keyboardController?.hide()
            focusManager.clearFocus()
        },
        isLoadingDocument = isLoadingDocument,
        errorMessage = errorMessage,
        currentPageForDisplay = displayPage(),
        currentPageLabel = pdfPageRangeLabel(
            pageIndex = currentPage,
            pageCount = totalDisplayPages,
            displayMode = displayMode,
            settings = pdfSpreadSettings
        ),
        totalPages = totalPages,
        pagerStatePageCount = pagerState.pageCount,
        isTabsEnabled = isPdfTabStripVisible,
        openTabs = openTabs,
        activeTabBookId = activeTabBookId,
        usePdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
        effectiveFileType = effectiveFileType,
        onNavigateBack = { if (ownsPaneGlobals) saveStateAndExit() },
        onTabClick = { changeTab(it, PdfTabAction.SELECT) },
        onTabClose = { changeTab(it, PdfTabAction.CLOSE) },
        onNewTabClick = { if (ownsPaneGlobals) showNewTabSheet = true },
    ) {
        VisibleTools(surfaceState)
        ToolbarOverflow(surfaceState)
    }

    ReflowProgressOverlay(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .animatedPadding(top = topInset)
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        showStandardBars = showTopBar,
        isReflowingThisBook = isReflowingThisBook,
        reflowProgressValue = reflowProgressValue
    )
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun androidx.compose.foundation.layout.RowScope.VisibleTools(surfaceState: PdfViewerSurfaceState) = with(surfaceState) {
    val isTtsPlayingOrLoading = surfaceState.speech.playingOrLoading
    var isPageSliderVisible by surfaceState.isPageSliderVisible
    var isEditMode by surfaceState.isEditMode
    val isTtsSessionActive = surfaceState.speech.sessionActive
    var showPenPlayground by surfaceState.showPenPlayground
    var isScrollLocked by surfaceState.isScrollLocked
    var showAllTextHighlights by surfaceState.showAllTextHighlights
    var showThemePanel by surfaceState.showThemePanel
    var showBrightnessSheet by surfaceState.showBrightnessSheet
    var showScreenOrientationSheet by surfaceState.showScreenOrientationSheet
    var showDictionarySettingsSheet by surfaceState.showDictionarySettingsSheet
    var showAiHubSheet by surfaceState.showAiHubSheet
    var showBars by surfaceState.showBars
    var isHighlightingLoading by surfaceState.isHighlightingLoading

    val topToolbarTools = io.github.fpqc.doxa.shared.ui.sharedPdfToolbarTools(
        toolOrder = toolOrder,
        hiddenToolNamesOrIds = hiddenTools,
        bottomToolNamesOrIds = bottomTools,
        placement = io.github.fpqc.doxa.shared.ui.SharedReaderToolbarPlacement.TOP,
    )
    val hasTopToolbarContent = topToolbarTools.isNotEmpty() || io.github.fpqc.doxa.BuildConfig.DEBUG
    if (hasTopToolbarContent) {
        PdfToolbarStrip(
            topToolbarTools = topToolbarTools,
            isScrollLocked = isScrollLocked,
            isEditMode = isEditMode,
            isTtsSessionActive = isTtsSessionActive,
            isSliderActive = isPageSliderVisible,
            onOpenSplit = if (!isSplitPane) onOpenSplit else null,
            onShowThemePanel = { if (ownsPaneGlobals) showThemePanel = true },
            onShowBrightnessControl = { if (ownsPaneGlobals) showBrightnessSheet = true },
            onToggleScrollLock = { toggleScrollLock() },
            onShowDictionarySettings = { if (ownsPaneGlobals) showDictionarySettingsSheet = true },
            onShowPenPlayground = { if (ownsPaneGlobals) showPenPlayground = true },
            onImportSvg = { importDemoSvg() },
            onShowScreenOrientation = { if (ownsPaneGlobals) showScreenOrientationSheet = true },
            onShowSlider = { togglePageSlider() },
            onShowToc = { if (ownsPaneGlobals) coroutineScope.launch { drawerState.open() } },
            onSearchClick = { if (ownsPaneGlobals) { searchState.isSearchActive = true; showBars = true } },
            onToggleHighlights = { toggleHighlights() },
            onShowAiHub = { if (ownsPaneGlobals) showAiHubSheet = true },
            onToggleEditMode = { toggleEditing() },
            onToggleTts = { toggleSpeech() },
            isTtsPlayingOrLoading = isTtsPlayingOrLoading,
            showAllTextHighlights = showAllTextHighlights,
            isHighlightingLoading = isHighlightingLoading,
            onGenerateDemoAnnotations = { generateDemoInk() },
            includeDebugActions = io.github.fpqc.doxa.BuildConfig.DEBUG,
        )
    }
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun ToolbarOverflow(surfaceState: PdfViewerSurfaceState) = with(surfaceState) {
    val isTtsSessionActive = surfaceState.speech.sessionActive
    val pdfDocument by surfaceState.pdfDocument
    var displayMode by surfaceState.displayMode
    var tapToNavigateEnabled by surfaceState.tapToNavigateEnabled
    var pageTurnAnimationEnabled by surfaceState.pageTurnAnimationEnabled
    var rightToLeftPagination by surfaceState.rightToLeftPagination
    val virtualPages by surfaceState.virtualPages
    val isMusicianMode by surfaceState.isMusicianMode
    var showVisualOptionsSheet by surfaceState.showVisualOptionsSheet
    var showTtsSettingsSheet by surfaceState.showTtsSettingsSheet
    var showTtsReplacementsSheet by surfaceState.showTtsReplacementsSheet
    var showFileInfoDialog by surfaceState.showFileInfoDialog
    var showCustomizeToolsSheet by surfaceState.showCustomizeToolsSheet
    var showBars by surfaceState.showBars
    var isKeepScreenOn by surfaceState.isKeepScreenOn
    val isPrintBlockedForPasswordProtectedPdf by surfaceState.isPrintBlockedForPasswordProtectedPdf

    PdfToolbarMenu(
        hiddenTools = hiddenTools,
        toolOrder = toolOrder,
        displayMode = displayMode,
        isRightToLeftPagination = rightToLeftPagination,
        isKeepScreenOn = isKeepScreenOn,
        isTtsSessionActive = isTtsSessionActive,
        isBookmarked = isBookmarked,
        canDeletePage = virtualPages.getOrNull(currentPage) is VirtualPage.BlankPage,
        isReflowingThisBook = isReflowingThisBook,
        hasReflowFile = hasReflowFile,
        isPdfDocumentLoaded = pdfDocument != null,
        canPrintDocument = !isPrintBlockedForPasswordProtectedPdf,
        effectiveFileType = effectiveFileType,
        onShowCustomizeTools = { if (ownsPaneGlobals) showCustomizeToolsSheet = true },
        onShowVisualOptions = { if (ownsPaneGlobals) showVisualOptionsSheet = true },
        tapToNavigateEnabled = tapToNavigateEnabled,
        onToggleTapToNavigate = {
            if (ownsPaneGlobals) {
                tapToNavigateEnabled = !tapToNavigateEnabled
                saveTapToNavigateSetting(context, tapToNavigateEnabled)
            }
        },
        pageTurnAnimationEnabled = pageTurnAnimationEnabled,
        onTogglePageTurnAnimation = {
            if (ownsPaneGlobals) {
                pageTurnAnimationEnabled = !pageTurnAnimationEnabled
                savePageTurnAnimationSetting(context, pageTurnAnimationEnabled)
            }
        },
        onChangeDisplayMode = { if (ownsPaneGlobals) displayMode = it },
        onSetRightToLeftPagination = { enabled ->
            if (ownsPaneGlobals) {
                rightToLeftPagination = enabled
                savePdfRightToLeftPagination(context, enabled)
            }
        },
        onToggleKeepScreenOn = {
            if (ownsPaneGlobals) {
                isKeepScreenOn = !isKeepScreenOn
                saveKeepScreenOn(context, isKeepScreenOn)
            }
        },
        onStartAutoScroll = {
            if (ownsPaneGlobals) {
                surfaceState.autoScroll.start()
                showBars = !isMusicianMode
            }
        },
        onShowTtsSettings = { if (ownsPaneGlobals) showTtsSettingsSheet = true },
        onShowTtsReplacements = { if (ownsPaneGlobals) showTtsReplacementsSheet = true },
        onToggleBookmark = onBookmarkClick,
        onShowFileInfo = { if (ownsPaneGlobals) showFileInfoDialog = true },
        onInsertPage = onInsertPage,
        onDeletePage = onDeletePage,
        onReflowAction = { reflow() },
        onShare = requestShare,
        onSaveCopy = requestSaveCopy,
        onPrint = onPrintDocument,
    ) { tool, closeMenu ->
        HiddenTool(surfaceState, tool, closeMenu)
    }
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
private fun HiddenTool(surfaceState: PdfViewerSurfaceState, tool: PdfReaderTool, closeMenu: () -> Unit) = with(surfaceState) {
    val isTtsPlayingOrLoading = surfaceState.speech.playingOrLoading
    var isPageSliderVisible by surfaceState.isPageSliderVisible
    var isEditMode by surfaceState.isEditMode
    val isTtsSessionActive = surfaceState.speech.sessionActive
    var isScrollLocked by surfaceState.isScrollLocked
    var showAllTextHighlights by surfaceState.showAllTextHighlights
    var showThemePanel by surfaceState.showThemePanel
    var showBrightnessSheet by surfaceState.showBrightnessSheet
    var showScreenOrientationSheet by surfaceState.showScreenOrientationSheet
    var showDictionarySettingsSheet by surfaceState.showDictionarySettingsSheet
    var showAiHubSheet by surfaceState.showAiHubSheet
    var showBars by surfaceState.showBars
    var isHighlightingLoading by surfaceState.isHighlightingLoading

    HiddenPdfToolMenuItem(
        tool = tool,
        isTtsPlayingOrLoading = isTtsPlayingOrLoading,
        showAllTextHighlights = showAllTextHighlights,
        isHighlightingLoading = isHighlightingLoading,
        isEditMode = isEditMode,
        isScrollLocked = isScrollLocked,
        isTtsSessionActive = isTtsSessionActive,
        isSliderActive = isPageSliderVisible,
        closeMenu = closeMenu,
        onShowThemePanel = { if (ownsPaneGlobals) showThemePanel = true },
        onShowBrightnessControl = { if (ownsPaneGlobals) showBrightnessSheet = true },
        onToggleScrollLock = { toggleScrollLock() },
        onShowDictionarySettings = { if (ownsPaneGlobals) showDictionarySettingsSheet = true },
        onOpenSplit = if (!isSplitPane) onOpenSplit else null,
        onShowSlider = { togglePageSlider() },
        onShowToc = { if (ownsPaneGlobals) coroutineScope.launch { drawerState.open() } },
        onSearchClick = { if (ownsPaneGlobals) { searchState.isSearchActive = true; showBars = true } },
        onToggleHighlights = { toggleHighlights() },
        onShowAiHub = { if (ownsPaneGlobals) showAiHubSheet = true },
        onToggleEditMode = { toggleEditing() },
        onToggleTts = { toggleSpeech() },
        onShowScreenOrientation = { if (ownsPaneGlobals) showScreenOrientationSheet = true },
    )
}

@Composable
@androidx.compose.runtime.NonSkippableComposable
internal fun androidx.compose.foundation.layout.BoxScope.PdfBottomNavigation(surfaceState: PdfViewerSurfaceState) = with(surfaceState) {
    val isPageSliderVisible by surfaceState.isPageSliderVisible
    val isEditMode by surfaceState.isEditMode
    val isScrollLocked by surfaceState.isScrollLocked
    val showAllTextHighlights by surfaceState.showAllTextHighlights
    val isBubbleZoomModeActive by surfaceState.isBubbleZoomModeActive
    val systemUiMode by surfaceState.systemUiMode
    var showBrightnessSheet by surfaceState.showBrightnessSheet
    var showScreenOrientationSheet by surfaceState.showScreenOrientationSheet
    var showBars by surfaceState.showBars
    val isBottomToolbarEnabled by surfaceState.isBottomToolbarEnabled
    val isHighlightingLoading by surfaceState.isHighlightingLoading
    var showThemePanel by surfaceState.showThemePanel
    var showDictionarySettingsSheet by surfaceState.showDictionarySettingsSheet
    var showAiHubSheet by surfaceState.showAiHubSheet
    val showBottomBar = showBars && !isEditMode && isBottomToolbarEnabled
    PdfBottomBar(
        modifier = Modifier.align(Alignment.BottomCenter),
        showStandardBars = showBottomBar,
        searchStateActive = searchState.isSearchActive,
        systemUiMode = systemUiMode,
        navBarHeightDp = with(surfaceState.density.value) { surfaceState.navBarHeight.value.toDp() },
        hiddenTools = hiddenTools,
        toolOrder = toolOrder,
        bottomTools = bottomTools,
        isTtsPlayingOrLoading = speech.playingOrLoading,
        showAllTextHighlights = showAllTextHighlights,
        isHighlightingLoading = isHighlightingLoading,
        isEditMode = isEditMode,
        isScrollLocked = isScrollLocked,
        isTtsSessionActive = speech.sessionActive,
        isSliderActive = isPageSliderVisible,
        ttsErrorMessage = null,
        onShowThemePanel = { if (ownsPaneGlobals) showThemePanel = true },
        onShowBrightnessControl = { if (ownsPaneGlobals) showBrightnessSheet = true },
        onToggleScrollLock = { toggleScrollLock() },
        onShowDictionarySettings = { if (ownsPaneGlobals) showDictionarySettingsSheet = true },
        onShowSlider = { togglePageSlider() },
        onOpenSplit = if (!isSplitPane) onOpenSplit else null,
        onShowToc = { if (ownsPaneGlobals) coroutineScope.launch { drawerState.open() } },
        onSearchClick = { if (ownsPaneGlobals) { searchState.isSearchActive = true; showBars = true } },
        onToggleHighlights = { toggleHighlights() },
        onShowAiHub = { if (ownsPaneGlobals) showAiHubSheet = true },
        onToggleEditMode = { toggleEditing() },
        onToggleTts = { toggleSpeech() },
        onShowScreenOrientation = { if (ownsPaneGlobals) showScreenOrientationSheet = true },
        showBubbleZoom = isComicFile,
        isBubbleZoomModeActive = isBubbleZoomModeActive,
        onToggleBubbleZoom = { toggleBubbleZoom() },
    )
}

private fun PdfViewerSurfaceState.toggleBubbleZoom() {
    var isBubbleZoomModeActive by this.isBubbleZoomModeActive
    var showBubbleZoomDownloadDialog by this.showBubbleZoomDownloadDialog
    if (!ownsPaneGlobals) {
        return
    } else if (isOss) {
        showBanner(
            "Bubble Zoom is only available in Playstore version of Doxa",
            isError = true
        )
    } else if (!isBubbleZoomModeActive && !viewModel.comics.isSpeechBubbleModelAvailable(context)) {
        showBubbleZoomDownloadDialog = true
    } else {
        isBubbleZoomModeActive = !isBubbleZoomModeActive
    }
}

private fun PdfViewerSurfaceState.toggleScrollLock() {
    var isScrollLocked by this.isScrollLocked
    if (ownsPaneGlobals) {
        val nextLocked = !isScrollLocked
        isScrollLocked = nextLocked
        savePdfScrollLocked(context, bookId, nextLocked)
        // The camera is recorded by the debounced lock saver once the locked view has reported
        // it. Saving here captured the host mirror a frame before the vertical reader started
        // reporting, so locking itself moved the document to page one.
    }
}

private fun PdfViewerSurfaceState.togglePageSlider() {
    var isPageSliderVisible by this.isPageSliderVisible
    var displayMode by this.displayMode
    var showBars by this.showBars
    if (ownsPaneGlobals) {
        val currentPageForSlider = if (displayMode == DisplayMode.PAGINATION) currentPaginationDisplayPage() else verticalReaderState.currentPage
        val nextState = readerSliderToggleState(
            isCurrentlyToggledOn = isPageSliderVisible,
            currentPage = currentPageForSlider
        )
        pageScrub.sync(nextState.bookmarkPosition.currentPage)
        isPageSliderVisible = nextState.isToggledOn
        showBars = true
    }
}

private fun PdfViewerSurfaceState.toggleHighlights() {
    var showAllTextHighlights by this.showAllTextHighlights
    var isHighlightingLoading by this.isHighlightingLoading
    if (ownsPaneGlobals) {
        if (!showAllTextHighlights && !isHighlightingLoading) {
            showAllTextHighlights = true
            isHighlightingLoading = true
        } else if (showAllTextHighlights) {
            showAllTextHighlights = false
            isHighlightingLoading = false
        }
    }
}

private fun PdfViewerSurfaceState.toggleEditing() {
    var isEditMode by this.isEditMode
    var showBars by this.showBars
    if (ownsPaneGlobals) {
        val newEditMode = !isEditMode
        if (!newEditMode) keyboardController?.hide()
        isEditMode = newEditMode
        if (!newEditMode) showBars = true
    }
}

private fun PdfViewerSurfaceState.toggleSpeech() {
    if (ownsPaneGlobals) {
        if (speech.sessionActive) {
            Timber.d("TTS button clicked: Stopping TTS")
            ttsController.stop()
            speechAdvance.cancel()
        } else {
            startTtsWithPermissionCheck(null, null)
        }
    }
}

private fun PdfViewerSurfaceState.displayPage(): Int {
    val mode by displayMode
    return if (mode == DisplayMode.PAGINATION) currentPaginationDisplayPage() else verticalReaderState.currentPage
}

internal fun PdfViewerSurfaceState.appendDemoInk(
    saves: PdfDocumentSaves,
    pages: List<VirtualPage>,
    page: Int,
    strokes: List<PdfAnnotation>,
): Boolean {
    val layout by virtualPages
    if (!ownsPaneGlobals || saves !== documentSaves || layout !== pages || page !in pages.indices) return false
    if (strokes.isEmpty()) return false
    var ink by allAnnotations
    ink = ink + (page to (ink[page].orEmpty() + strokes))
    strokes.forEach { undoStack.add(HistoryAction.Add(page, it)) }
    redoStack.clear()
    return true
}

private fun PdfViewerSurfaceState.importDemoSvg() {
    if (!ownsPaneGlobals) return
    val page = displayPage()
    val saves = documentSaves
    val layout by virtualPages
    val pages = layout
    val app = context
    coroutineScope.launch {
        val strokes = withContext(Dispatchers.IO) {
            SvgToAnnotationConverter.importSvgFromAssets(app, "demo_art.svg", page)
        }
        if (!ownsPaneGlobals || documentSaves !== saves || layout !== pages) return@launch
        if (appendDemoInk(saves, pages, page, strokes)) {
            showBanner(context.getString(R.string.msg_imported_svg_strokes))
        } else {
            showBanner(context.getString(R.string.error_import_svg_failed), isError = true)
        }
    }
}

private fun PdfViewerSurfaceState.generateDemoInk() {
    if (!ownsPaneGlobals) return
    val page = displayPage()
    val layout by virtualPages
    appendDemoInk(documentSaves, layout, page, DemoAnnotationGenerator.generateDemoAnnotations(page))
}

// The pager can still point at page zero (or the old spread) while restoring.
private fun PdfViewerSurfaceState.navigationDisplayPage(): Int {
    val restored by initialScrollDone
    val pending by pendingRestorePage
    return pdfPageToPersist(restored, pendingPaginationSpreadRestorePage.value ?: currentPage, pending)
}

internal fun PdfViewerSurfaceState.reflowTargetPage(): Int {
    val layout by virtualPages
    return textPageForDisplay(layout, navigationDisplayPage())
}

private fun PdfViewerSurfaceState.reflow() {
    if (!ownsPaneGlobals) return
    val saves = documentSaves
    val target = reflowTargetPage()
    coroutineScope.launch {
        if (!ownsPaneGlobals || documentSaves !== saves) return@launch
        saveAllData(true).join()
        if (!ownsPaneGlobals || documentSaves !== saves) return@launch
        val item = if (hasReflowFile) uiState.allRecentFiles.find { it.bookId == reflowBookId } else null
        if (item != null) viewModel.switchToFileSeamlessly(item, target)
        else viewModel.generateAndImportReflowFile(bookId, effectivePdfUri, originalFileName, target)
    }
}

internal enum class PdfTabAction { SELECT, CLOSE, OPEN }

internal fun PdfViewerSurfaceState.changeTab(tabBookId: String, action: PdfTabAction) {
    if (!ownsPaneGlobals) return
    val saves = documentSaves
    coroutineScope.launch {
        if (!ownsPaneGlobals || documentSaves !== saves) return@launch
        val selected = tabBookId == activeTabBookId
        if (action != PdfTabAction.CLOSE) {
            val active by currentBookId
            active?.let { tabStateMap[it] = navigationDisplayPage() }
        }
        if (action != PdfTabAction.CLOSE || selected) saveAllData(true).join()
        if (!ownsPaneGlobals || documentSaves !== saves) return@launch
        if (action != PdfTabAction.OPEN && openTabs.none { it.bookId == tabBookId }) return@launch
        if (action == PdfTabAction.CLOSE) {
            val last = selected && openTabs.size == 1
            viewModel.closeTab(tabBookId)
            if (last) onNavigateBack()
        } else {
            viewModel.switchTab(tabBookId)
        }
    }
}

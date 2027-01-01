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
package io.github.fpqc.doxa

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.pdf.PdfSplitPdfPicker
import io.github.fpqc.doxa.pdf.PdfSplitReaderScreen
import io.github.fpqc.doxa.pdf.PdfViewerScreen
import io.github.fpqc.doxa.shared.PdfSplitPaneState
import io.github.fpqc.doxa.shared.samePdfDocument
import io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination
import timber.log.Timber

internal fun ReaderScreenState.canChooseSplitPartnerFor(origin: ReaderScreenState): Boolean =
    selectedPdfUri != null && selectedPdfUri == origin.selectedPdfUri && selectedBookId == origin.selectedBookId &&
        fixedDocumentOpenId == origin.fixedDocumentOpenId && !pdfSplitWorkspace.isOpen && !isLoading

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@Composable
internal fun AppPdfRoute(viewModel: MainViewModel, uiState: ReaderScreenState) {
    Timber.d("Navigating to PDF Viewer Screen (${SharedMobileAppDestination.PDF_VIEWER.route}).")
    val pdfUri = uiState.selectedPdfUri
    val initialPage = uiState.initialPageInBook
    val initialBookmarksJson = uiState.initialBookmarksJson

    val bookId =
        uiState.selectedBookId
            ?: uiState.allRecentFiles.find { it.uriString == uiState.selectedPdfUri.toString() }?.bookId
            ?: uiState.rawLibraryFiles.find { it.uriString == uiState.selectedPdfUri.toString() }?.bookId
            ?: uiState.recentFiles.find { it.uriString == uiState.selectedPdfUri.toString() }?.bookId

    if (pdfUri != null) {
        var showPdfSplitPicker by remember(pdfUri, bookId, uiState.fixedDocumentOpenId, uiState.pdfSplitWorkspace.isOpen, uiState.isLoading) {
            mutableStateOf(false)
        }
            val navItem = bookId?.let { id ->
                uiState.allRecentFiles.find { it.bookId == id }
                    ?: uiState.rawLibraryFiles.find { it.bookId == id }
                    ?: uiState.recentFiles.find { it.bookId == id }
            }
            Timber.tag(PDF_RENAME_TRACE_TAG).i(
                "navigation.pdf routeBookId=$bookId selectedBookId=${uiState.selectedBookId} " +
                    "uri=$pdfUri displayName=${navItem?.displayName} title=${navItem?.title} " +
                    "customName=${navItem?.customName} usePdfFileName=${uiState.usePdfFileNameAsDisplayName}"
            )
            Timber.i("Displaying PDF Viewer for URI: $pdfUri, initialPage: $initialPage")
            Box(modifier = Modifier.fillMaxSize()) {
                if (uiState.pdfSplitWorkspace.isOpen) {
                    PdfSplitReaderScreen(
                        workspace = uiState.pdfSplitWorkspace,
                        availablePdfs = uiState.rawLibraryFiles.filter {
                            it.type == FileType.PDF && !it.isDeleted && it.isAvailable
                        },
                        usePdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
                        viewModel = viewModel,
                        onFocusPane = { pane, sessionId ->
                            viewModel.focusPdfSplitPane(
                                pane = pane,
                                expectedSessionId = sessionId,
                            )
                        },
                        onClosePane = { pane, sessionId ->
                            val remainsOpen = viewModel.closePdfSplitPane(
                                pane = pane,
                                expectedSessionId = sessionId,
                            )
                            if (!remainsOpen) viewModel.clearSelectedFile()
                        },
                        onCloseWorkspace = viewModel::closePdfSplitWorkspace,
                        onSwapPanes = viewModel::swapPdfSplitPanes,
                        onDividerChange = { fraction, orientation, revision ->
                            viewModel.setPdfSplitDividerFraction(
                                fraction = fraction,
                                orientation = orientation,
                                expectedRevision = revision,
                            )
                        },
                        onOpenDocument = { selectedBookId, targetPane, sessionId, revision ->
                            viewModel.openPdfSplitPane(
                                bookId = selectedBookId,
                                targetPane = targetPane,
                                expectedRevision = revision,
                                expectedSessionId = sessionId,
                            )
                        },

                    )
                } else {
                    PdfViewerScreen(
                        pdfUri = pdfUri,
                        initialPage = initialPage,
                        initialBookmarksJson = initialBookmarksJson,
                        onNavigateBack = {
                            Timber.d("Back action triggered from PDF Viewer.")
                            viewModel.clearSelectedFile()
                        },
                        onSavePosition = viewModel::savePdfReadingPosition,
                        onBookmarksChanged = { bookmarksJson ->
                            if (bookId != null) {
                                viewModel.saveBookmarks(
                                    bookId = bookId,
                                    bookmarksJson = bookmarksJson,
                                    documentUri = pdfUri,
                                )
                            } else {
                                Timber.w("Could not find bookId to save PDF bookmarks for URI: ${uiState.selectedPdfUri}")
                            }
                        },

                        viewModel = viewModel,
                        onOpenSplit = { showPdfSplitPicker = true },
                    )
                }

                if (uiState.isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }

                CustomTopBanner(bannerMessage = uiState.bannerMessage)
            }
            if (showPdfSplitPicker && !uiState.pdfSplitWorkspace.isOpen) {
                PdfSplitPdfPicker(
                    availablePdfs = uiState.rawLibraryFiles.filter {
                            it.type == FileType.PDF &&
                            !it.isDeleted &&
                            it.isAvailable &&
                            it.uriString?.let { uri ->
                                !PdfSplitPaneState(
                                    bookId = it.bookId,
                                    uriString = uri,
                                ).samePdfDocument(
                                    PdfSplitPaneState(
                                        bookId = bookId.orEmpty(),
                                        uriString = pdfUri.toString(),
                                    ),
                                )
                            } == true
                    },
                    usePdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
                    onDismiss = { showPdfSplitPicker = false },
                    onDocumentSelected = { item ->
                        showPdfSplitPicker = false
                        if (viewModel.uiState.value.canChooseSplitPartnerFor(uiState)) {
                            viewModel.openPdfSplit(item.bookId)
                    }
                    },
                )
            }
        } else if (uiState.isLoading) {
            Timber.d("PDF URI is null but loading is in progress. Showing loading indicator.")
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            Timber.w("PDF URI is null in ViewModel state while on PDF screen. Navigating back to Main.")
        }
}

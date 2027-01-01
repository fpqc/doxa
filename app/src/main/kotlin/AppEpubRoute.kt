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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavHostController
import io.github.fpqc.doxa.epubreader.EpubReaderScreen
import io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination
import timber.log.Timber

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@Composable
internal fun AppEpubRoute(viewModel: MainViewModel, navController: NavHostController, uiState: ReaderScreenState) {
    val context = LocalContext.current
    val nowListeningHost = viewModel.nowListeningHost
    val nowListening by nowListeningHost.state.collectAsStateWithLifecycle()
    Timber.d("Navigating to EPUB Reader Screen (${SharedMobileAppDestination.EPUB_READER.route}).")
    val epubBook = uiState.selectedEpubBook
    val isLoading = uiState.isLoading
    val errorMessage = uiState.errorMessage
    val initialLocator = uiState.initialLocator
    val initialCfi = uiState.initialCfi
    val initialBookmarksJson = uiState.initialBookmarksJson
    val renderMode = uiState.renderMode

    when {
        epubBook != null -> {
            // A tab switch swaps the book on the same route. Keying on the book id makes
            // that a clean reopen: every reader-scoped remember (paging anchors, search state,
            // TTS queue) is discarded instead of leaking into the next book.
            androidx.compose.runtime.key(uiState.selectedBookId) {
                Timber.i("Displaying EPUB Reader for Book: ${epubBook.title}, initialLocator: $initialLocator")
                val coverPath = uiState.recentFiles.find { it.uriString == uiState.selectedEpubUri.toString() }?.coverImagePath
                val epubUri = uiState.selectedEpubUri
                val customFonts by viewModel.customFonts.collectAsStateWithLifecycle()

                Box(modifier = Modifier.fillMaxSize()) {
                    val quoteMigration = androidx.compose.runtime.remember(epubBook) {
                        io.github.fpqc.doxa.epubreader.EpubQuoteMigration(epubBook, context, uiState.selectedBookId)
                    }
                    EpubReaderScreen(
                        onOpenAppSettings = { navController.navigateIfReady(SharedMobileAppDestination.SETTINGS) },
                        quoteMigration = quoteMigration,
                        epubBook = epubBook,
                        renderMode = renderMode,
                        initialLocator = initialLocator,
                        initialCfi = initialCfi,
                        initialBookmarksJson = initialBookmarksJson,
                        coverImagePath = coverPath,
                        onNavigateBack = {
                            Timber.d("Back action from EPUB Reader. Clearing selected file to navigate home.")
                            viewModel.clearSelectedFile()
                        },
                        onSavePosition = { locator, positionCfi, progress, captured ->
                            Timber.d("Auto-saving EPUB position: Locator $locator, Progress $progress%")
                            epubUri?.let { uri ->
                                viewModel.saveEpubReadingPosition(uri, locator, positionCfi, progress, quoteMigration::store, captured)
                            }
                        },
                        onBookmarksChanged = { bookmarksJson ->
                            // Prefer the explicit selection: a delayed save from one book
                            // must not be attributed to whichever book is active when it runs.
                            val bookId = uiState.selectedBookId
                                ?: uiState.recentFiles.find { it.uriString == uiState.selectedEpubUri.toString() }?.bookId
                            if (bookId != null) {
                                viewModel.saveBookmarks(bookId, bookmarksJson)
                            } else {
                                Timber.w("Could not find bookId to save bookmarks for URI: ${uiState.selectedEpubUri}")
                            }
                        },

                        onRenderModeChange = viewModel::setRenderMode,
                        customFonts = customFonts,
                        onImportFonts = viewModel::importFonts,
                        viewModel = viewModel,
                        nowListening = nowListening,
                        onNowListeningTogglePlayback = nowListeningHost::togglePlayback,
                        onNowListeningSkipBack = nowListeningHost::skipBack,
                        onNowListeningSkipForward = nowListeningHost::skipForward,
                        onNowListeningSkipChunkBack = nowListeningHost::skipChunkBack,
                        onNowListeningSkipChunkForward = nowListeningHost::skipChunkForward,
                        onNowListeningStop = nowListeningHost::stop,
                    )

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
            }
        }
        isLoading -> {
            Timber.d("EPUB Reader: Showing loading indicator.")
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        errorMessage != null -> {
            Timber.e("EPUB Reader: Showing error message - $errorMessage")
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(stringResource(R.string.error_message_format, errorMessage), color = MaterialTheme.colorScheme.error)
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = {
                    viewModel.clearSelectedFile()
                }) {
                    Text(stringResource(R.string.action_go_back))
                }
            }
        }
        else -> {
            Timber.w("EPUB Book is null and not loading/error state on EPUB screen. Navigating back.")
        }
    }
}

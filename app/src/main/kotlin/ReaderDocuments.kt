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

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.epub.CalibreBundleResult
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.hasReadableExtractedContent
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.AppReaderSessionAction
import io.github.fpqc.doxa.shared.AppReaderSessionPhase
import io.github.fpqc.doxa.shared.MobileReaderSessionRestoreAction
import io.github.fpqc.doxa.shared.mobileStartupBehaviorAllowsReaderRestore
import io.github.fpqc.doxa.shared.reduce
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

internal data class ReaderOpenTarget(
    val uri: Uri,
    val bookId: String,
    val type: FileType,
    val originalDisplayName: String? = null,
    val bundleResult: CalibreBundleResult? = null,
    val initialPageOverride: Int? = null,
    val isInitialPageExplicit: Boolean = false,
    val initialLocatorOverride: Locator? = null,
    val initialCfiOverride: String? = null,
    val preserveTtsOnOpen: Boolean = false,
    val persistToLibrary: Boolean = true,
    val librarySearchDeepLink: SharedLibrarySearchDeepLink? = null,
)

/** Reader-session transitions share one request sequence and the existing UI snapshot. */
internal class ReaderDocuments(
    private val appContext: Context,
    private val prefs: SharedPreferences,
    private val appGraph: AndroidAppGraph,
    private val intake: LibraryIntake,
    private val scope: CoroutineScope,
    private val reader: MutableStateFlow<ReaderScreenState>,
) {
    val pending = PendingReaderOpens(reader)
    private val bookStore = appGraph.bookStore
    private val reflowOpener = ReflowBookOpener(appContext, appGraph)
    private val epubRecoveryMutex = Mutex()

    private fun persistReaderSession(bookId: String, type: FileType) {
        prefs.edit {
            putString(KEY_LAST_OPEN_BOOK_ID, bookId)
            putString(KEY_LAST_OPEN_FILE_TYPE, type.name)
        }
    }

    private fun clearPersistedReaderSession() {
        prefs.edit {
            remove(KEY_LAST_OPEN_BOOK_ID)
            remove(KEY_LAST_OPEN_FILE_TYPE)
        }
    }

    fun forgetRemoved(id: String) {
        if (pending.startup.isCurrent() && prefs.getString(KEY_LAST_OPEN_BOOK_ID, null) == id) {
            clearPersistedReaderSession()
        }
    }

    fun close(temporary: Boolean = false) {
        pending.close()
        if (!temporary) clearPersistedReaderSession()
    }

    /** Summary rows omit both sidecars. The reader still guards against local edits (#556). */
    fun openSummary(item: RecentFileItem, uri: Uri, tabs: AppTabState? = null) {
        persistReaderSession(item.bookId, item.type)
        val openingId = reader.updateAndGet { state ->
            state.openFixedDocument(item, uri, tabs = tabs ?: state.tabState)
        }.fixedDocumentOpenId
        backfillReaderSidecarSnapshot(openingId, uri, item.bookId)
    }

    private fun backfillReaderSidecarSnapshot(openingId: Long, uri: Uri, bookId: String) {
        scope.launch(Dispatchers.IO) {
            val full = runCatching { bookStore.getFileByBookId(bookId) }.getOrNull() ?: return@launch
            reader.update { it.withFixedSidecars(openingId, uri, full) }
        }
    }

    /** Register any private-copy cleanup barrier before the reader can publish the document. */
    fun prepareOpen(target: ReaderOpenTarget): Job = with(target) {
        val openBookStartTime = System.currentTimeMillis()
        ReaderPerfLog.d("FileOpen start bookId=$bookId type=$type")
        Timber.tag("FileOpenPerf")
            .d("[$bookId] openBook START | type=$type | displayName=$originalDisplayName")
        if (type in PDF_VIEWER_FILE_TYPES) {
            Timber.tag(PDF_RENAME_TRACE_TAG).i(
                "viewModel.openBook.start bookId=$bookId type=$type uri=$uri " +
                    "originalDisplayName=$originalDisplayName selectedBookId=${reader.value.selectedBookId} " +
                    "usePdfFileName=${reader.value.usePdfFileNameAsDisplayName}"
            )
        }

        val lookup = pending.begin()
        scope.launch(start = CoroutineStart.LAZY) {
            if (!lookup.isCurrent()) return@launch
            val request = reader.updateAndGet { state ->
                state.beginDocument(
                    bookId, type, uri,
                    locator = initialLocatorOverride,
                    cfi = initialCfiOverride,
                    page = initialPageOverride,
                    explicit = isInitialPageExplicit,
                    fromSpeech = preserveTtsOnOpen,
                    temporary = !persistToLibrary,
                    search = librarySearchDeepLink,
                )
            }.readerOpenId

            if (type in PDF_VIEWER_FILE_TYPES) {
                val recentItem = bookStore.getFileByBookId(bookId)
                if (!reader.value.isCurrentOpen(request, bookId)) return@launch
                Timber.tag(PDF_RENAME_TRACE_TAG).i(
                    "viewModel.openBook.pdfBranch bookId=$bookId uri=$uri " +
                        "dbDisplayName=${recentItem?.displayName} dbTitle=${recentItem?.title} " +
                        "dbCustomName=${recentItem?.customName} dbType=${recentItem?.type} " +
                        "initialPage=${initialPageOverride ?: recentItem?.lastPage} persistToLibrary=$persistToLibrary"
                )

                Timber.tag("FileOpenPerf")
                    .d("[$bookId] Branch: PDF | elapsed=${System.currentTimeMillis() - openBookStartTime}ms")
                reader.update { state ->
                    markReaderSessionReady(state, bookId).copy(
                        selectedPdfUri = uri,
                        initialPageInBook = initialPageOverride ?: recentItem?.lastPage,
                        initialPageInBookIsExplicit = isInitialPageExplicit,
                        isOpeningFromTtsNotification = preserveTtsOnOpen,
                        initialBookmarksJson = recentItem?.bookmarksJson,
                    )
                }
                ReaderPerfLog.d("FileOpen ready bookId=$bookId type=$type elapsed=${System.currentTimeMillis() - openBookStartTime}ms")
                if (persistToLibrary) {
                    persistReaderSession(bookId, type)
                    intake.record(
                        uri,
                        type,
                        bookId,
                        customDisplayName = originalDisplayName,
                        isRecent = true,
                        sourceFolderUri = null,
                        bundleResult = bundleResult
                    )
                }
            } else if (type in EPUB_READER_FILE_TYPES) {
                val recentItem = bookStore.getFileForReading(bookId)
                if (!reader.value.isCurrentOpen(request, bookId)) return@launch
                Timber.tag("FileOpenPerf")
                    .d("[$bookId] Branch: ${type.name} | elapsed=${System.currentTimeMillis() - openBookStartTime}ms")
                val fromSpeech = io.github.fpqc.doxa.tts.TaskRemovalResume.take(appContext, recentItem)
                val resume = (fromSpeech ?: SourceResume.read(recentItem)).takeIf { initialLocatorOverride == null }
                val locator = initialLocatorOverride ?: resume?.locator
                val cfi = initialCfiOverride ?: resume?.cfi
                logCloudSyncTrace {
                    "android.reader.open_epub_position book=$bookId " +
                        "overrideLocator=$initialLocatorOverride overrideCfi=${initialCfiOverride.cloudSyncPreview()} " +
                        (recentItem?.cloudSyncTraceSummary("recent") ?: "recent=null") +
                        " chosenLocator=$locator chosenCfi=${cfi.cloudSyncPreview()}"
                }

                reader.update {
                    it.copy(
                        selectedEpubUri = uri,
                        initialLocator = locator,
                        initialCfi = cfi,
                        initialBookmarksJson = recentItem?.bookmarksJson,
                        initialHighlightsJson = recentItem?.highlightsJson,
                    )
                }
                ReaderPerfLog.d("FileOpen ready bookId=$bookId type=$type elapsed=${System.currentTimeMillis() - openBookStartTime}ms")
                if (persistToLibrary) {
                    persistReaderSession(bookId, type)
                }

                if (!reader.value.isCurrentOpen(request, bookId)) return@launch
                try {
                    val book = reflowOpener.open(type, bookId, originalDisplayName, uri)
                    if (!reader.value.isCurrentOpen(request, bookId)) return@launch
                    if (persistToLibrary) {
                        intake.record(
                            uri, type, bookId, book, originalDisplayName,
                            isRecent = true, sourceFolderUri = null, bundleResult = bundleResult
                        )
                    }
                    reader.update { it.completeReflowOpen(request, bookId, book) }
                    Timber.tag("FileOpenPerf").d("[$bookId] $type complete in ${System.currentTimeMillis() - openBookStartTime}ms")
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    Timber.e(error, "Error opening $type for $bookId")
                    val message = when (type) {
                        FileType.EPUB -> R.string.error_load_epub
                        FileType.MOBI -> R.string.error_load_mobi
                        FileType.FB2 -> R.string.error_load_fb2
                        else -> R.string.error_load_file
                    }
                    reader.update { it.failReflowOpen(request, bookId, appContext.getString(message, error.message)) }
                }
            } else {
                reader.update { state ->
                    state.failAndCloseDocument(bookId, appContext.getString(R.string.error_unsupported_file_type))
                }
            }
        }
    }

    fun restore(pendingExternalFileRemovals: () -> List<PendingExternalFileRemoval>) {
        val currentState = reader.value
        // The persisted session is left untouched when startup should stop at the library, so
        // choosing "open last book" later still resumes what was being read.
        if (!mobileStartupBehaviorAllowsReaderRestore(currentState.startupBehavior)) {
            return
        }
        val readerSession = readerSessionState(currentState)
        if (!readerSession.canRestorePersistedReader || currentState.selectedPdfUri != null || currentState.selectedEpubUri != null) {
            return
        }

        val persistedTypeName = prefs.getString(KEY_LAST_OPEN_FILE_TYPE, null)
        val restoreBookId = prefs.getString(KEY_LAST_OPEN_BOOK_ID, null) ?: return

        scope.launch {
            val startup = pending.startup
            if (!startup.isCurrent()) return@launch
            val removal = pendingExternalFileRemovals().firstOrNull { it.bookId == restoreBookId }
            val item = bookStore.getFileForReading(restoreBookId)
            if (!startup.isCurrent() || !reader.value.canStartReaderRestore(currentState.readerOpenId)) return@launch
            val restoreUri = item?.getUri()
            val restoreAction = androidReaderSessionRestoreAction(
                restoreBookId,
                persistedTypeName,
                if (removal?.uriString != null && removal.uriString == item?.uriString && item.sourceFolderUri == null) {
                    setOf(restoreBookId)
                } else emptySet(),
                item,
                restoreUri,
            )
            when (restoreAction) {
                MobileReaderSessionRestoreAction.NONE -> return@launch
                MobileReaderSessionRestoreAction.CLEAR_PERSISTED_SESSION -> {
                    Timber.tag("ReaderRestore")
                        .w("Skipping stale or unavailable restore for bookId=$restoreBookId.")
                    clearPersistedReaderSession()
                    return@launch
                }
                MobileReaderSessionRestoreAction.RESTORE -> Unit
            }
            checkNotNull(item)
            checkNotNull(restoreUri)

            when {
                item.type in PDF_VIEWER_FILE_TYPES -> {
                    reader.startReaderRestore(currentState.readerOpenId, item, restoreUri) ?: return@launch
                    persistReaderSession(item.bookId, item.type)
                    Timber.tag("ReaderRestore").i("Restored reader session for ${item.bookId} (${item.type}).")
                }
                item.type in EPUB_READER_FILE_TYPES -> {
                    val resume = io.github.fpqc.doxa.tts.TaskRemovalResume.take(appContext, item) ?: SourceResume.read(item)

                    val request = reader.startReaderRestore(
                        currentState.readerOpenId, item, restoreUri, resume,
                    ) ?: return@launch

                    runCatching {
                        reflowOpener.open(item.type, item.bookId, item.displayName, restoreUri)
                    }.onSuccess { restoredBook ->
                        if (!reader.value.isCurrentOpen(request, item.bookId)) return@launch
                        reader.update { it.completeReflowOpen(request, item.bookId, restoredBook) }
                        persistReaderSession(item.bookId, item.type)
                        Timber.tag("ReaderRestore").i("Restored reader session for ${item.bookId} (${item.type}).")
                    }.onFailure { error ->
                        if (error is CancellationException) throw error
                        if (!reader.value.isCurrentOpen(request, item.bookId)) return@launch
                        Timber.tag("ReaderRestore").e(error, "Failed to restore EPUB-like session for ${item.bookId}")
                        clearPersistedReaderSession()
                        reader.update { state ->
                            if (!state.isCurrentOpen(request, item.bookId)) {
                                state
                            } else {
                                state.failAndCloseDocument(
                                    item.bookId, appContext.getString(R.string.error_load_file, error.message),
                                )
                            }
                        }
                    }
                }
                else -> {
                    clearPersistedReaderSession()
                }
            }
        }
    }

    /** The viewport probes once per attachment. Never claim a newer request or a pending tab. */
    suspend fun checkContent(expected: Long, book: EpubBook): Content {
        val current = reader.value
        if (current.readerOpenId != expected || current.selectedEpubBook !== book) return Content.Missing
        if (current.readerSession.isLoading) return Content.Recovering
        val readable = withContext(Dispatchers.IO) { book.hasReadableExtractedContent() }
        val latest = reader.value
        if (latest.readerOpenId != expected || latest.selectedEpubBook !== book) return Content.Missing
        if (readable) return Content.Ready

        val bookId = latest.selectedBookId ?: return Content.Missing
        val uri = latest.selectedEpubUri ?: return Content.Missing
        val type = latest.selectedFileType ?: return Content.Missing
        if (type !in EPUB_READER_FILE_TYPES || pending.hasLiveLookup() ||
            latest.readerSession.phase != AppReaderSessionPhase.READY
        ) return Content.Missing

        val request = reader.startReaderRecovery(expected, bookId, type, uri) ?: return Content.Missing
        // Recovery outlives the calling composition, including a rotation during extraction.
        scope.launch {
            epubRecoveryMutex.withLock {
                if (!reader.value.isCurrentOpen(request, bookId)) return@withLock
                try {
                    val item = bookStore.getFileByBookId(bookId)
                    if (!reader.value.isCurrentOpen(request, bookId)) return@withLock
                    val restored = reflowOpener.open(item?.type ?: type, bookId, item?.displayName ?: book.fileName, uri)
                    check(withContext(Dispatchers.IO) { restored.hasReadableExtractedContent() }) {
                        "Book content not found. Reopen the book to recreate its cache."
                    }
                    reader.update { it.completeReflowOpen(request, bookId, restored) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    Timber.tag("EpubRecovery").e(error, "Failed to recover missing extracted content for $bookId")
                    reader.update {
                        it.failReflowOpen(request, bookId, appContext.getString(R.string.error_load_file, error.message))
                    }
                }
            }
        }
        return Content.Recovering
    }

    enum class Content { Ready, Recovering, Missing }

    fun switchToFileSeamlessly(item: RecentFileItem, syncPosition: Int?) {
        val lookup = pending.reserveSwitch()
        scope.launch {
            if (!lookup.isCurrent()) return@launch
            Timber.tag("FileSwitch")
                .d("Starting seamless switch to ${item.bookId}, position: $syncPosition")

            // Keep the old page visible until the replacement is ready.
            // Callers hand us summary-projected items, which never carry
            // bookmarks/highlights; pull the full row so the seamlessly
            // opened reader starts with its saved state.
            val effectiveItem = runCatching {
                bookStore.getFileByBookId(item.bookId)
            }.getOrElse { if (it is CancellationException) throw it else null } ?: item
            if (!lookup.isCurrent()) return@launch

            reader.update { it.copy(isLoading = true, errorMessage = null) }

            val uri = effectiveItem.getUri() ?: run {
                lookup.finishLookup()
                reader.update {
                    it.copy(
                        isLoading = false, errorMessage = appContext.getString(R.string.error_file_location_not_found)
                    )
                }
                return@launch
            }

            val type = effectiveItem.type
            val bookId = effectiveItem.bookId

            if (type in PDF_VIEWER_FILE_TYPES) {
                val layout = appGraph.pageLayoutRepository.getLayoutOrNull(bookId)
                if (!lookup.isCurrent()) return@launch
                val page = io.github.fpqc.doxa.pdf.displayPageForText(layout, syncPosition, effectiveItem.lastPage)
                persistReaderSession(bookId, type)
                val request = reader.updateAndGet { state ->
                    state.openFixedDocument(
                        effectiveItem, uri, page = page, explicit = true, bookmarks = effectiveItem.bookmarksJson,
                    )
                }.readerOpenId

                delay(50)
                if (!reader.value.isCurrentOpen(request, bookId)) return@launch

                intake.record(
                    uri,
                    type,
                    bookId,
                    customDisplayName = effectiveItem.displayName,
                    isRecent = true,
                    sourceFolderUri = null
                )
            } else if (type in EPUB_READER_FILE_TYPES) {
                var committed: Long? = null
                try {
                    val epubBook = reflowOpener.open(type, bookId, effectiveItem.displayName, uri)
                    if (!lookup.isCurrent()) return@launch
                    persistReaderSession(bookId, type)
                    val request = reader.updateAndGet { state ->
                        state.openReflowDocument(effectiveItem, uri, epubBook, syncPosition)
                    }.readerOpenId

                    committed = request
                    delay(50)
                    if (!reader.value.isCurrentOpen(request, bookId)) return@launch

                    intake.record(
                        uri,
                        type,
                        bookId,
                        epubBook,
                        effectiveItem.displayName,
                        isRecent = true,
                        sourceFolderUri = null
                    )
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (e: Exception) {
                    val current = committed?.let { reader.value.isCurrentOpen(it, bookId) } ?: lookup.finishLookup()
                    if (!current) return@launch
                    Timber.e(e, "Failed to switch seamlessly to $type book: $bookId")
                    reader.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = appContext.getString(R.string.error_load_file, e.message),
                            readerSession = it.readerSession.reduce(AppReaderSessionAction.SeamlessSwitchFailed)
                        )
                    }
                }
            } else {
                lookup.finishLookup()
                reader.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = appContext.getString(R.string.error_unsupported_file_type),
                        readerSession = it.readerSession.reduce(AppReaderSessionAction.SeamlessSwitchFailed)
                    )
                }
            }
        }
    }

    private companion object {
        private const val KEY_LAST_OPEN_BOOK_ID = "last_open_book_id"
        private const val KEY_LAST_OPEN_FILE_TYPE = "last_open_file_type"
    }
}

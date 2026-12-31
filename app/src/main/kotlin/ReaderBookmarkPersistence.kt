package io.github.fpqc.doxa

import android.net.Uri
import io.github.fpqc.doxa.data.AndroidBookStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber

/** Bind snapshots to the originating book even if the reader switches tabs before lookup finishes. */
internal class ReaderBookmarkPersistence(
    private val scope: CoroutineScope,
    private val bookStore: AndroidBookStore,
    private val readerWrites: ReaderStateWrites,
    private val scheduleReaderMetadataFlush: (String, String) -> Unit,
) {
    fun save(
        bookId: String,
        bookmarksJson: String,
        documentUri: Uri?,
        wipeProtection: Boolean,
    ) {
        val stableBookId = bookId.trim()
        if (stableBookId.isNotEmpty()) {
            enqueueBookmarkSave(stableBookId, bookmarksJson, documentUri, wipeProtection)
            return
        }

        val stableDocumentUri = documentUri?.toString()?.takeIf(String::isNotBlank)
        if (stableDocumentUri == null) {
            Timber.w("PdfBookmarkDebug: saveBookmarks called with no stable book identity.")
            return
        }

        // URI lookup is only a fallback for callers that genuinely do not have a
        // book id. Never consult mutable selected-reader state here: a delayed
        // save from one reader must not be applied to whichever reader is active
        // when that save happens to run.
        scope.launch {
            val item = bookStore.getFileByUri(stableDocumentUri)
            if (item != null) {
                enqueueBookmarkSave(item.bookId, bookmarksJson, documentUri, wipeProtection)
            } else {
                Timber.w("PdfBookmarkDebug: no book found for explicit URI=$stableDocumentUri")
            }
        }
    }

    private fun enqueueBookmarkSave(
        bookId: String,
        bookmarksJson: String,
        documentUri: Uri?,
        wipeProtection: Boolean,
    ) {
        Timber.d("Queueing bookmark save bookId=$bookId documentUri=$documentUri")
        readerWrites.bookmark(bookId) {
            // Last line of defense against tab-switch wipes: a stale empty
            // snapshot must never overwrite persisted bookmarks. Matches the
            // highlights noop guard (shared BookmarkPersistencePolicy).
            // Fail open: only skip on positive knowledge, so a transient read
            // failure can never swallow a real user edit. Explicit user edits
            // bypass this via saveBookmarksUserEdit (delete-all must persist).
            if (wipeProtection) {
                val existingResult = runCatching { bookStore.getFileByBookId(bookId)?.bookmarksJson }
                if (existingResult.isSuccess &&
                    io.github.fpqc.doxa.shared.shouldSkipBookmarkSave(existingResult.getOrNull(), bookmarksJson)
                ) {
                    Timber.d("Skipping bookmark save bookId=$bookId")
                    return@bookmark
                }
            }
            bookStore.updateBookmarks(bookId, bookmarksJson)
            scheduleReaderMetadataFlush(bookId, "bookmarks")
        }
    }
}

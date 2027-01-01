package io.github.fpqc.doxa.epubreader

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import io.github.fpqc.doxa.MainViewModel
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator

/** Writes may outlive this reader. Capture the book and document that own the edits
 * when the session starts, including when a tab switches before conversion finishes. */
@Composable
internal fun rememberBookAnnotations(
    readerCacheBookId: String, epubBook: EpubBook, editingBookId: String?, editingUri: Uri?,
    restored: QuoteOpening, quoteMigration: EpubQuoteMigration, paginator: BookPaginator?,
    initialHighlightsJson: String?, initialBookmarksJson: String?,
    viewModel: MainViewModel, onBookmarksChanged: (String) -> Unit,
): AnnotationSession {
    val context = LocalContext.current.applicationContext
    val annotations = remember(readerCacheBookId) {
        AnnotationSession(AnnotationRecords(restored.highlights, restored.bookmarks), viewModel.annotationWrites) { prior, next ->
            if (editingBookId != null) {
                val removed = prior.highlights.mapNotNull { it.identity?.itemId } + prior.bookmarks.mapNotNull { it.identity?.itemId }
                val kept = next.highlights.mapNotNull { it.identity?.itemId } + next.bookmarks.mapNotNull { it.identity?.itemId }
                val deleted = removed - kept.toSet()
                if (deleted.isNotEmpty()) viewModel.sftp?.client?.reading?.deleted(editingBookId, deleted)
            }
            if (prior.highlights != next.highlights && editingBookId != null) {
                val json = highlightsToJson(quoteMigration.highlights(next.highlights, saving = true))
                viewModel.saveHighlights(editingBookId, json)
                if (initialHighlightsJson == null && next.highlights.isNotEmpty()) {
                    clearHighlightsFromPrefs(context, epubBook.title)
                }
            }
            if (prior.bookmarks != next.bookmarks) {
                val json = bookmarksToJson(quoteMigration.bookmarks(next.bookmarks, saving = true))
                if (editingBookId != null) viewModel.saveBookmarksUserEdit(editingBookId, json, editingUri)
                else onBookmarksChanged(json)
            }
        }
    }
    LaunchedEffect(annotations, paginator, initialHighlightsJson, initialBookmarksJson) {
        val book = paginator ?: return@LaunchedEffect
        annotations.attachSnapshots(
            book.layoutSources,
            marks = { initialHighlightsJson?.let { quoteMigration.highlights(parseHighlightsJson(it), false) }.orEmpty() },
            pins = {
                initialBookmarksJson?.let {
                    quoteMigration.bookmarks(loadBookmarks(context, epubBook.title, epubBook.chapters, it), false)
                }.orEmpty()
            },
        )
    }
    LaunchedEffect(annotations) {
        snapshotFlow { annotations.highlights.toList() }.collect { annotations.capture() }
    }
    DisposableEffect(annotations) { onDispose { annotations.capture() } }
    return annotations
}

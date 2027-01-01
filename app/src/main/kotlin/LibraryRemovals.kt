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
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.epub.ImportedFileCache
import io.github.fpqc.doxa.search.LibraryContentSearch
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Local removal only. Cloud retirement and removing a download have separate authorization. */
internal class LibraryRemovals(
    private val context: Context,
    private val graph: AndroidAppGraph,
    private val search: LibraryContentSearch,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<ReaderScreenState>,
) {
    private val store = graph.bookStore

    /** Folder deregistration also needs this cleanup, without deleting the source or its sidecars. */
    suspend fun cleanupLocal(id: String) {
        graph.pdfTextRepository.clearBookText(id)
        try {
            ImportedFileCache.clearBookCache(context, id)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            Timber.e(failure, "Failed to clear imported file cache for $id")
        }
        graph.bookCacheDao.deleteEntireBookCache(id)
        search.remove(id)
    }

    fun deleteSelected(confirmed: List<RecentFileItem>) {
        if (confirmed.isEmpty()) return
        // A delayed confirmation must not operate on a replacement selection.
        val selection = state.value.contextualActionItems
        if (selection.size != confirmed.size) return
        // Projection may have refreshed progress or tags without changing the deletion target.
        val byId = confirmed.associateBy { it.bookId }
        for (book in selection) {
            val target = byId[book.bookId] ?: return
            if (book.uriString != target.uriString || book.sourceFolderUri != target.sourceFolderUri) return
        }
        state.update {
            if (it.contextualActionItems != selection) return
            it.withClearedLibraryBookSelection()
        }
        scope.launch {
            withContext(Dispatchers.IO) {
                val (folder, managed) = selection.partition { it.sourceFolderUri != null }
                if (folder.isNotEmpty()) {
                    for (book in folder) {
                        cleanupLocal(book.bookId)
                        deleteFolderSource(book)
                    }
                    store.deleteFilePermanently(folder.map { it.bookId })
                }
                if (managed.isNotEmpty()) {
                    store.deleteFilePermanently(managed.map { it.bookId })
                    managed.forEach { cleanupLocal(it.bookId) }
                }
            }
            val count = selection.size
            banner(context.resources.getQuantityString(R.plurals.banner_books_removed_library, count, count))
        }
    }

    /** Only explicit permanent deletion of a folder selection reaches SAF. */
    private fun deleteFolderSource(book: RecentFileItem) {
        val folder = book.sourceFolderUri ?: return
        try {
            book.uriString?.let {
                val file = DocumentFile.fromSingleUri(context, it.toUri())
                if (file != null && file.exists() && !file.delete()) {
                    Timber.e("Failed to delete folder file via SAF: ${book.displayName}")
                }
            }
        } catch (error: Exception) {
            Timber.e(error, "Error deleting physical file for ${book.bookId}")
        }
        try {
            val root = DocumentFile.fromTreeUri(context, folder.toUri()) ?: return
            val hidden = root.findFile(".${book.bookId}.json")
            val legacy = root.findFile("${book.bookId}.json")
            hidden?.delete()
            legacy?.delete()
        } catch (error: Exception) {
            Timber.e(error, "Error deleting metadata file for ${book.bookId}")
        }
    }

    fun deleteReflow(id: String, onDeleted: () -> Unit) {
        if (!id.endsWith("_reflow")) return
        scope.launch {
            if (store.getFileByBookId(id) == null) return@launch
            cleanupLocal(id)
            store.deleteFilePermanently(listOf(id))
            onDeleted()
        }
    }

    fun clearReflowCache() {
        scope.launch {
            withContext(Dispatchers.IO) {
                for (name in listOf("reflow_cache", "reflow_images")) {
                    val dir = File(context.cacheDir, name)
                    if (dir.exists()) dir.deleteRecursively()
                }
                val ids = store.getAllBookIdsForMaintenance().filter { it.endsWith("_reflow") }
                if (ids.isNotEmpty()) {
                    ids.forEach { cleanupLocal(it) }
                    store.deleteFilePermanently(ids)
                }
            }
            banner(context.getString(R.string.banner_reflow_cache_cleared))
        }
    }

    fun deleteStreamedBooksForCatalog(catalogId: String) {
        scope.launch {
            val count = withContext(Dispatchers.IO) {
                val ids = store.getAllFilesForSync().mapNotNull {
                    if (it.isOpdsStream() && it.getUri()?.getQueryParameter("catalogId") == catalogId) it.bookId else null
                }
                for (id in ids) {
                    cleanupLocal(id)
                    try {
                        val dir = File(context.cacheDir, "$OPDS_STREAM_CACHE_PREFIX${id.hashCode()}")
                        if (dir.exists()) dir.deleteRecursively()
                    } catch (error: Exception) {
                        Timber.e(error, "Failed to clean stream cache for $id")
                    }
                }
                if (ids.isNotEmpty()) store.deleteFilePermanently(ids)
                ids.size
            }
            if (count > 0) banner(context.getString(R.string.banner_removed_streaming_books, count))
        }
    }

    private fun banner(message: String) {
        val delivery = BannerDelivery(message)
        state.update { it.copy(bannerDelivery = delivery) }
    }
}

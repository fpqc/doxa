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
import android.net.Uri
import androidx.core.net.toUri
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epub.CalibreBundleExtractor
import io.github.fpqc.doxa.shared.MobileImportOutcome
import io.github.fpqc.doxa.shared.SharedImportOutcomeCounts
import io.github.fpqc.doxa.shared.record
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

internal sealed interface PreparedBook {
    data class Copied(val target: ReaderOpenTarget) : PreparedBook
    data class Restored(val item: RecentFileItem) : PreparedBook
    data class Duplicate(val item: RecentFileItem) : PreparedBook
    data object Unsupported : PreparedBook
    data object Failed : PreparedBook
    data object RestoreFailed : PreparedBook
}

/** Owns provider reads. A single selection hands its result to the reader before publication. */
internal class LibraryImports(
    private val context: Context,
    private val graph: AndroidAppGraph,
    private val journal: ExternalDocuments,
    private val intake: LibraryIntake,
    private val sftp: LibrarySftp?,
) {
    data class Source(val name: String?, val type: FileType?)

    suspend fun describe(uri: Uri): Source = withContext(Dispatchers.IO) {
        val name = getFileNameFromUri(uri, context)
        val mime = try {
            context.contentResolver.getType(uri)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: RuntimeException) {
            Timber.w(failure, "Could not read provider MIME type for $uri")
            null
        }
        Source(name, resolveFileTypeFromMetadata(name, mime))
    }

    suspend fun prepare(uri: Uri): PreparedBook = withContext(Dispatchers.IO) {
        try {
            prepareCopy(uri, describe(uri))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: OriginalImportFailed) {
            PreparedBook.RestoreFailed
        } catch (failure: RuntimeException) {
            Timber.e(failure, "Import failed for URI: $uri")
            PreparedBook.Failed
        }
    }

    private suspend fun prepareCopy(uri: Uri, source: Source): PreparedBook {
        val hash = FileHasher.calculateSha256 { context.contentResolver.openInputStream(uri) }
            ?: return if (source.type == null) PreparedBook.Unsupported else PreparedBook.Failed
        // Re-read the current row after startup cleanup. A restore independently verifies its copy.
        if (!journal.beforeReimport(hash)) return PreparedBook.Failed
        val existing = graph.bookStore.getFileByBookId(hash)
        if (existing != null) {
            val restored = graph.bookImporter.restoreOriginal(existing, uri, source.type, graph.bookStore)
            if (restored != null) return PreparedBook.Restored(restored)
            // The private-file probe can suspend. Keep a concurrent rename, attachment or removal.
            val latest = graph.bookStore.getFileByBookId(hash)
            if (latest != null) return PreparedBook.Duplicate(latest)
            return if (source.type == null) PreparedBook.Unsupported else PreparedBook.Failed
        }

        val name = source.name ?: "Unknown File"
        var type = source.type
        if (name.endsWith(".zip", ignoreCase = true) || type == FileType.CBZ) {
            val bundle = CalibreBundleExtractor.processZip(context, uri, hash, graph.bookImporter, graph.bookArtifactStore)
            if (bundle != null) {
                return PreparedBook.Copied(ReaderOpenTarget(bundle.internalBookUri, hash, bundle.type, name, bundle))
            }
            if (type == null) type = FileType.CBZ
        }
        if (type == null) return PreparedBook.Unsupported
        val copy = graph.bookImporter.importBook(uri) ?: return PreparedBook.Failed
        return PreparedBook.Copied(ReaderOpenTarget(copy.toUri(), hash, type, name))
    }

    /** Preserve picker order and publish the eligible IDs once, back on the caller's dispatcher. */
    suspend fun batch(uris: List<Uri>): SharedImportOutcomeCounts {
        val additions = mutableListOf<String>()
        val counts = withContext(Dispatchers.IO) {
            var totals = SharedImportOutcomeCounts()
            for (uri in uris) {
                val outcome = when (val book = prepare(uri)) {
                    is PreparedBook.Copied -> with(book.target) {
                        intake.record(
                            this.uri, type, bookId, customDisplayName = originalDisplayName,
                            isRecent = false, batch = additions, bundleResult = bundleResult,
                        )
                        MobileImportOutcome.ADDED
                    }
                    is PreparedBook.Restored -> MobileImportOutcome.ADDED
                    is PreparedBook.Duplicate -> MobileImportOutcome.DUPLICATE
                    PreparedBook.Unsupported -> MobileImportOutcome.UNSUPPORTED
                    PreparedBook.RestoreFailed, PreparedBook.Failed -> MobileImportOutcome.FAILED
                }
                totals = totals.record(outcome)
            }
            totals
        }
        sftp?.added(additions)
        return counts
    }
}

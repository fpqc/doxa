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
import timber.log.Timber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import androidx.core.net.toUri
import io.github.fpqc.doxa.data.AndroidBackupRestoreCoordinator
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.SharedFileCapabilities
import kotlinx.coroutines.NonCancellable
import io.github.fpqc.doxa.shared.SharedTransferPlan

private const val BOOKS_DIR = "books"

internal class OriginalImportFailed : IllegalStateException()

class BookImporter(private val context: Context) {

    private val booksDir = File(context.filesDir, BOOKS_DIR)

    init {
        if (!booksDir.exists()) {
            booksDir.mkdirs()
        }
    }

    /**
     * Imports a book from a source URI into the app's private storage.
     * @param sourceUri The content or file URI of the book to import.
     * @return The [File] object for the imported book, or null if the import failed.
     */
    suspend fun importBook(sourceUri: Uri): File? = withContext(Dispatchers.IO) {
        try {
            val fileExtension = getFileExtension(sourceUri)
            val destinationFileName = "${UUID.randomUUID()}.$fileExtension"
            val destinationFile = File(booksDir, destinationFileName)
            val transfer = SharedTransferPlan.appOwnedAtomic(
                transferId = UUID.randomUUID().toString(),
                destinationName = destinationFileName,
            )
            val staged = File(booksDir, ".${transfer.transferId}.stage")

            val inputStream = context.contentResolver.openInputStream(sourceUri)
                ?: throw Exception("Could not open input stream for URI: $sourceUri")
            inputStream.use { input ->
                writeAndReplaceAppOwnedFileAtomically(staged, destinationFile) { output ->
                    input.copyTo(output)
                }
            }

            Timber.i("Successfully imported book to: ${destinationFile.absolutePath}")
            return@withContext destinationFile

        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to import book from URI: $sourceUri")
            return@withContext null
        }
    }

    /**
     * A matching book ID may be a database-only restore. Reconnect the bytes to
     * the existing row instead of reimporting its metadata or resetting position.
     * A provider can change between the initial hash and the copy, so verify the
     * private copy itself before making it visible.
     */
    internal suspend fun restoreOriginal(
        existing: RecentFileItem,
        source: Uri,
        sourceType: FileType?,
        store: AndroidBookStore
    ): RecentFileItem? = withContext(Dispatchers.IO) {
        if (existing.isDeleted || existing.sourceFolderUri != null) return@withContext null
        val previous = AndroidBackupRestoreCoordinator.privateOriginal(context.filesDir, existing.uriString)
            ?: return@withContext null
        if (previous.exists()) return@withContext null
        // A Calibre ZIP can be identified by its container hash while the
        // installed book is an extracted EPUB. Never install the ZIP as an EPUB.
        if (sourceType != existing.type) throw OriginalImportFailed()
        val copy = importBook(source) ?: throw OriginalImportFailed()
        var installed = false
        try {
            if (FileHasher.calculateSha256 { copy.inputStream() } != existing.bookId) throw OriginalImportFailed()
            val uri = copy.toUri()
            withContext(NonCancellable) {
                installed = store.restoreMissingOriginal(existing, uri)
            }
            if (!installed) throw OriginalImportFailed()
            existing.copy(uriString = uri.toString(), isAvailable = true)
        } finally {
            if (!installed) copy.delete()
        }
    }

    /**
     * Deletes a book file from the app's private storage using its URI string.
     * @param uriString The string representation of the file's URI.
     * @return True if the file was successfully deleted, false otherwise.
     */
    suspend fun deleteBookByUriString(uriString: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val file = File(uriString.toUri().path ?: return@withContext false)
            if (file.exists() && file.parentFile?.name == BOOKS_DIR) {
                val deleted = file.delete()
                if (deleted) {
                    Timber.i("Successfully deleted book file: ${file.path}")
                } else {
                    Timber.w("Failed to delete book file: ${file.path}")
                }
                return@withContext deleted
            }
        } catch (e: Exception) {
            Timber.e(e, "Error deleting book file for URI string: $uriString")
        }
        return@withContext false
    }

    fun createBookFile(fileNameWithExtension: String): File {
        if (!booksDir.exists()) booksDir.mkdirs()
        return File(booksDir, fileNameWithExtension)
    }

    private fun getFileExtension(uri: Uri): String {
        val path = uri.path
        val pathExtension = path
            ?.let(::File)
            ?.extension
            ?.lowercase()
            ?.takeIf { it.isNotBlank() }
        if (pathExtension != null) return pathExtension

        val metadataType = SharedFileCapabilities.resolveFileTypeForMetadata(
            fileName = uri.lastPathSegment ?: path,
            mimeType = context.contentResolver.getType(uri)
        )
        return metadataType?.let(SharedFileCapabilities::primaryExtensionFor) ?: "tmp"
    }
}

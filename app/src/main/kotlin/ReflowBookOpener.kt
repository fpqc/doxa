package io.github.fpqc.doxa

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.MobiParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File

/** Full-content reads for open, restore, tab switching and extraction recovery. */
internal class ReflowBookOpener(
    private val appContext: Context,
    private val graph: AndroidAppGraph,
) {
    suspend fun open(
        type: FileType,
        bookId: String,
        displayName: String?,
        uri: Uri
    ): EpubBook = withContext(Dispatchers.IO) {
        appContext.contentResolver.openInputStream(uri).use { inputStream ->
            if (inputStream == null) {
                throw Exception("Could not open input stream")
            }

            val hint = displayName ?: getFileNameFromUri(uri, appContext) ?: when (type) {
                FileType.EPUB -> "unknown.epub"
                FileType.MOBI -> "unknown.mobi"
                FileType.FB2 -> "unknown.fb2"
                FileType.FODT -> "unknown.fodt"
                FileType.ODT -> "unknown.odt"
                else -> "unknown_doc"
            }
            when (type) {
                FileType.EPUB -> graph.epubParser.createEpubBook(
                    inputStream = inputStream,
                    bookId = bookId,
                    originalBookNameHint = hint,
                    sourceFingerprint = epubSourceFingerprint(uri)
                )

                FileType.MOBI -> graph.mobiParser.createMobiBook(
                    inputStream = inputStream,
                    bookId = bookId,
                    originalBookNameHint = hint
                ) ?: throw Exception(
                    if (MobiParser.isNativeParserAvailable) {
                        "MobiParser returned null. The file might be DRM-protected or invalid."
                    } else {
                        MobiParser.nativeParserUnavailableMessage()
                    }
                )

                FileType.FB2 -> graph.fb2Parser.createFb2Book(
                    inputStream = inputStream,
                    bookId = bookId,
                    originalBookNameHint = hint
                )

                FileType.ODT, FileType.FODT -> graph.odtParser.createOdtBook(
                    inputStream = inputStream,
                    bookId = bookId,
                    originalBookNameHint = hint,
                    isFlat = type == FileType.FODT
                ).forNativeReading()

                FileType.MD, FileType.TXT, FileType.HTML, FileType.DOCX, FileType.DOC -> graph.singleFileImporter.importSingleFile(
                    inputStream = inputStream,
                    type = type,
                    originalBookNameHint = hint,
                    bookId = bookId
                ).forNativeReading()

                else -> throw IllegalArgumentException("Unsupported reader type: $type")
            }
        }
    }

    private fun epubSourceFingerprint(uri: Uri): String? {
        return try {
            if (uri.scheme == "file") {
                val path = uri.path ?: return null
                val file = File(path)
                if (!file.isFile) return null
                "${file.length()}:${file.lastModified()}"
            } else {
                val document = DocumentFile.fromSingleUri(appContext, uri) ?: return null
                val length = document.length()
                val modified = document.lastModified()
                if (length <= 0L && modified <= 0L) null else "$length:$modified"
            }
        } catch (e: Exception) {
            Timber.w(e, "Failed to compute EPUB source fingerprint for $uri")
            null
        }
    }
}

internal fun getFileNameFromUri(uri: Uri, context: Context): String? {
    var fileName: String? = null
    if (uri.scheme == "content") {
        try {
            val cursor: Cursor? = context.contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex != -1) {
                        fileName = it.getString(nameIndex)
                    }
                }
            }
        } catch (e: SecurityException) {
            Timber.w(e, "Permission denied while resolving display name for URI: $uri")
        } catch (e: IllegalArgumentException) {
            Timber.w(e, "Provider rejected display-name query for URI: $uri")
        } catch (e: RuntimeException) {
            Timber.w(e, "Unexpected failure while resolving display name for URI: $uri")
        }
    }
    if (fileName == null) {
        fileName = uri.path
        val cut = fileName?.lastIndexOf('/')
        if (cut != -1) {
            fileName = fileName?.substring(cut!! + 1)
        }
    }
    return fileName ?: uri.lastPathSegment
}

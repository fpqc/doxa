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
package io.github.fpqc.doxa.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import io.github.fpqc.doxa.ReaderFontDiagnosticsTag
import io.github.fpqc.doxa.readerFontDiagnosticSummary
import io.github.fpqc.doxa.shared.SharedFontFiles
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

private const val MAX_IMPORTED_FONT_BASENAME_LENGTH = 120

class FontsRepository(private val context: Context) {
    private val fontDao = AppDatabase.getDatabase(context).customFontDao()
    private val files = context.filesDir
    private val fontsDir = File(files, FONTS_DIR)

    init {
        if (!fontsDir.exists()) {
            fontsDir.mkdirs()
        }
    }

    fun getAllFonts(): Flow<List<CustomFontEntity>> = fontDao.getAllFonts()
        .map { fonts -> fonts.map(files::transferredFont) }
        .flowOn(Dispatchers.IO)

    suspend fun getAllFontsForSync(): List<CustomFontEntity> =
        fontDao.getAllFontsIncludingDeleted().map(files::transferredFont)

    suspend fun getFontById(id: String): CustomFontEntity? = fontDao.getFontById(id)?.let(files::transferredFont)

    // Used when downloading from cloud
    fun getFontFile(fileName: String): File {
        return File(fontsDir, fileName)
    }

    suspend fun addFontFromSync(metadata: FontMetadata) = withContext(Dispatchers.IO) {
        val fontFile = File(fontsDir, metadata.fileName)
        val entity = CustomFontEntity(
            id = metadata.id,
            displayName = metadata.displayName,
            fileName = metadata.fileName,
            fileExtension = metadata.fileExtension,
            path = fontFile.absolutePath,
            timestamp = metadata.timestamp,
            isDeleted = metadata.isDeleted
        )
        fontDao.insertFont(entity)
    }

    suspend fun importFont(uri: Uri): Result<CustomFontEntity> = withContext(Dispatchers.IO) {
        try {
            val contentResolver = context.contentResolver
            val originalName = getFileName(uri) ?: "unknown.ttf"
            val extension = originalName.substringAfterLast('.', "").lowercase()
            val displayName = originalName.substringBeforeLast('.')

            Timber.tag(ReaderFontDiagnosticsTag).i(
                "import.start originalName='$originalName' extension='$extension' " +
                    readerFontDiagnosticSummary(displayName)
            )

            if (!SharedFontFiles.isSupportedFileName(originalName)) {
                Timber.tag(ReaderFontDiagnosticsTag).w(
                    "import.unsupported originalName='$originalName' extension='$extension'"
                )
                return@withContext Result.failure(Exception("Unsupported font format. Please use TTF, OTF, or WOFF2."))
            }

            val fontId = UUID.randomUUID().toString()
            val destinationFile = copyImportedFont(
                fontsDir, displayName, extension, fontId, contentResolver.openInputStream(uri)
            )
            val internalFileName = destinationFile.name

            val entity = CustomFontEntity(
                id = fontId,
                displayName = displayName,
                fileName = internalFileName,
                fileExtension = extension,
                path = destinationFile.absolutePath,
                timestamp = System.currentTimeMillis()
            )

            fontDao.insertFont(entity)
            Timber.tag(ReaderFontDiagnosticsTag).i(
                "import.saved displayName='$displayName' internalFileName='$internalFileName' " +
                    "exists=${destinationFile.exists()} bytes=${destinationFile.length()} " +
                    "path='${destinationFile.absolutePath}'"
            )
            Timber.d("Imported font: $displayName to ${destinationFile.absolutePath}")

            Result.success(entity)
        } catch (e: Exception) {
            Timber.tag(ReaderFontDiagnosticsTag).e(e, "import.failed uri='$uri'")
            Timber.e(e, "Failed to import font")
            Result.failure(e)
        }
    }

    suspend fun deleteFont(fontId: String) = withContext(Dispatchers.IO) {
        val font = getFontById(fontId) ?: return@withContext
        fontDao.markAsDeleted(fontId)

        // We delete the file locally to save space, but keep the DB entry as tombstone for sync
        val file = File(font.path)
        if (file.exists()) {
            file.delete()
        }
        Timber.d("Deleted font locally: ${font.displayName}")
    }

    suspend fun deletePermanently(fontId: String) = withContext(Dispatchers.IO) {
        val font = getFontById(fontId)
        font?.let {
            val file = File(it.path)
            if(file.exists()) file.delete()
        }
        fontDao.deletePermanently(fontId)
    }

    private fun getFileName(uri: Uri): String? {
        var result: String? = null
        if (uri.scheme == "content") {
            val cursor = context.contentResolver.query(uri, null, null, null, null)
            cursor?.use {
                if (it.moveToFirst()) {
                    val index = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index != -1) {
                        result = it.getString(index)
                    }
                }
            }
        }
        if (result == null) {
            result = uri.path
            val cut = result?.lastIndexOf('/')
            if (cut != -1) {
                result = result?.substring(cut!! + 1)
            }
        }
        return result
    }
}

internal fun importedFontFileName(displayName: String, extension: String): String {
    val safeBaseName = displayName
        .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
        .replace(Regex("""\s+"""), " ")
        .trim(' ', '.')
        .take(MAX_IMPORTED_FONT_BASENAME_LENGTH)
        .ifBlank { "font" }
    val safeExtension = extension
        .lowercase()
        .replace(Regex("""[^a-z0-9]"""), "")
        .ifBlank { "ttf" }
    return "$safeBaseName.$safeExtension"
}

internal fun copyImportedFont(
    fontsDir: File,
    displayName: String,
    extension: String,
    fontId: String,
    source: InputStream?,
): File {
    if (source == null) throw IOException("Could not open the selected font.")
    var created: File? = null
    try {
        return source.use { input ->
            val preferred = File(fontsDir, importedFontFileName(displayName, extension))
            val destination = if (preferred.createNewFile()) preferred else {
                // Reserve space before truncation so long names cannot lose the suffix.
                val suffix = "_${fontId.take(8)}"
                val base = preferred.nameWithoutExtension.take(MAX_IMPORTED_FONT_BASENAME_LENGTH - suffix.length)
                val alternate = File(fontsDir, "$base$suffix.${preferred.extension}")
                if (!alternate.createNewFile()) throw IOException("A font with this name already exists.")
                alternate
            }
            created = destination
            val bytes = destination.outputStream().use { output -> input.copyTo(output) }
            if (bytes == 0L) throw IOException("The selected font is empty.")
            destination
        }
    } catch (error: Exception) {
        created?.delete()
        throw error
    }
}

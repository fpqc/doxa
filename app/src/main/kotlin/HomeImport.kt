package io.github.fpqc.doxa

import android.net.Uri
import androidx.annotation.WorkerThread
import io.github.fpqc.doxa.data.AudiobookImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Check each picker entry in order, then resume the caller for publication. */
internal suspend fun <T> classifyHomeDocuments(
    documents: List<T>,
    isAudio: (T) -> Boolean,
): Pair<List<T>, List<T>> = withContext(Dispatchers.IO) {
    val audio = documents.filter {
        ensureActive()
        isAudio(it)
    }
    when (audio.size) {
        0 -> emptyList<T>() to documents
        documents.size -> audio to emptyList<T>()
        else -> {
            // A provider can return the same URI twice with different metadata.
            // As before, an audio match excludes every copy from the reader.
            val audioIds = audio.toHashSet()
            audio to documents.filterNot { it in audioIds }
        }
    }
}

/** Home import routes audio to Listen even when a provider hides the file extension. */
@WorkerThread
internal fun isAudiobookImportUri(context: android.content.Context, uri: Uri): Boolean {
    if (context.contentResolver.getType(uri)?.startsWith("audio/") == true) return true
    val name = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
    return AudiobookImporter.isSupportedAudiobookFileName(name)
}

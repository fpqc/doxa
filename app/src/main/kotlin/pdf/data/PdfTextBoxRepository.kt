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
package io.github.fpqc.doxa.pdf.data

import android.content.Context
import io.github.fpqc.doxa.data.AndroidBookArtifactPaths
import io.github.fpqc.doxa.logCloudAnnotationSyncTrace
import io.github.fpqc.doxa.data.writeJsonAtomically
import io.github.fpqc.doxa.data.withSidecarIoLock
import io.github.fpqc.doxa.shared.pdf.sharedPdfTextBoxParagraphsToJson
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.withContext
import java.io.File

class PdfTextBoxRepository(private val context: Context) {

    private fun getFile(bookId: String): File {
        val dir = File(context.filesDir, "textboxes")
        if (!dir.exists()) dir.mkdirs()
        // Length-bounded: raw titles can exceed the 255-byte filename limit.
        val name = AndroidBookArtifactPaths.sidecarName(
            prefix = "textboxes_",
            sanitizedId = bookId.replace("/", "_"),
            stableKey = bookId,
        )
        return File(dir, name)
    }

    /** Compare and append under the file lock. A stale layout must not overwrite another pane. */
    internal suspend fun installConverted(
        bookId: String,
        original: List<PdfTextBox>,
        replacement: List<PdfTextBox>,
    ) = withContext(Dispatchers.IO) {
        val deleted = PdfAnnotationDeletionStore.read(context, bookId).keys
        val file = getFile(bookId)
        file.withSidecarIoLock {
            val raw = if (file.exists()) file.readText() else "[]"
            val entries = Json.parseToJsonElement(raw).jsonArray
            val boxes = TextBoxSerializer.fromJson(raw)
            check(entries.size == boxes.size)
            // The reader tolerates invalid flags and skips malformed paragraph records.
            // Do not authorize a rewrite based on those defaults.
            entries.forEachIndexed { index, entry ->
                val obj = entry.jsonObject
                for (key in listOf("isBold", "isItalic", "isUnderline", "isStrikeThrough", "isLocked")) {
                    val flag = obj[key]?.jsonPrimitive ?: continue
                    check(!flag.isString && flag.booleanOrNull != null)
                }
                obj["paragraphs"]?.let { rawParagraphs ->
                    val encoded = sharedPdfTextBoxParagraphsToJson(boxes[index].paragraphs)
                    check(rawParagraphs == (encoded ?: JsonArray(emptyList())))
                }
            }
            check(boxes.filterNot { it.id in deleted } == original && replacement.none { it.id in deleted })
            check(replacement.take(original.size) == original)
            // Append only. Keep unknown fields and legacy numeric representation intact.
            val kept = entries.filterIndexed { index, _ -> boxes[index].id !in deleted }
            val added = TextBoxSerializer.toJson(replacement.drop(original.size))
            val json = JsonArray(kept + Json.parseToJsonElement(added).jsonArray).toString()
            check(TextBoxSerializer.fromJson(json) == replacement)
            file.writeJsonAtomically(json)
        }
    }

    suspend fun saveTextBoxes(
        bookId: String,
        textBoxes: List<PdfTextBox>,
        removedByReader: Set<String>? = null,
    ) {
        withContext(Dispatchers.IO) {
            val file = getFile(bookId)
            file.withSidecarIoLock {
                val previous = if (file.exists()) file.readText() else null
                // A second pane opened before conversion cannot know about these
                // boxes. Only a pane that actually loaded them may delete them.
                // Snapshot restoration (null) still replaces the whole sidecar.
                val merged = if (removedByReader != null && previous != null && "legacy-" in previous) {
                    val visible = textBoxes.mapTo(mutableSetOf()) { it.id }
                    textBoxes + TextBoxSerializer.fromJson(previous).filter {
                        it.id.startsWith("legacy-") && it.id !in visible && it.id !in removedByReader
                    }
                } else textBoxes
                if (merged.isEmpty()) {
                    if (file.exists()) file.delete()
                    return@withSidecarIoLock
                }
                val json = TextBoxSerializer.toJson(merged)
                if (previous == json) {
                    logCloudAnnotationSyncTrace {
                        "android.repository.save_textboxes_noop book=$bookId count=${textBoxes.size} " +
                            "bytes=${file.length()} ts=${file.lastModified()}"
                    }
                    return@withSidecarIoLock
                }
                file.writeJsonAtomically(json)
                logCloudAnnotationSyncTrace {
                    "android.repository.save_textboxes book=$bookId count=${textBoxes.size} " +
                        "bytes=${file.length()} ts=${file.lastModified()}"
                }
            }
        }
    }

    suspend fun loadTextBoxes(bookId: String): List<PdfTextBox> {
        return withContext(Dispatchers.IO) {
            val file = getFile(bookId)
            // Read under the sidecar lock: a reader landing between the
            // writer's backup rotation and staging install would otherwise
            // see no destination and return empty state that a later save
            // persists as a wipe.
            val deletedIds = PdfAnnotationDeletionStore.read(context, bookId).keys
            file.withSidecarIoLock {
                if (file.exists()) {
                    val textBoxes = TextBoxSerializer.fromJson(file.readText())
                    if (deletedIds.isEmpty()) textBoxes else textBoxes.filterNot { it.id in deletedIds }
                } else {
                    emptyList()
                }
            }
        }
    }

    fun getFileForSync(bookId: String): File {
        return getFile(bookId)
    }

    fun clearAll() {
        val dir = File(context.filesDir, "textboxes")
        if (dir.exists()) {
            dir.listFiles()?.forEach { it.delete() }
        }
    }

    fun deleteForBook(bookId: String) {
        val file = getFile(bookId)
        file.withSidecarIoLock {
            if (file.exists()) file.delete()
        }
    }
}

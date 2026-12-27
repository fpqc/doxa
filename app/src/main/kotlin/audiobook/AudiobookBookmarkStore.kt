package io.github.fpqc.doxa.audiobook

import io.github.fpqc.doxa.shared.SharedAudiobookPart
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * The player uses absolute milliseconds. Persist "part:<stable ID>:<local ms>" so inserting
 * earlier files cannot move a bookmark. Numeric keys are legacy absolute positions.
 */
internal class AudiobookBookmarkStore(
    private val filesDir: File,
    private val bookId: String,
    private val parts: List<SharedAudiobookPart> = emptyList(),
) {
    private val offsets = parts.associate { it.partId to it.startOffsetMs }
    private val file: File
        get() {
            require(bookId.isNotBlank() && bookId != "." && bookId != ".." && '/' !in bookId && '\\' !in bookId)
            return File(filesDir, "audiobooks/$bookId/bookmarks.json")
        }

    private fun readKeys(): MutableMap<String, String> {
        val source = file
        if (Files.notExists(source.toPath())) return mutableMapOf()
        return Json.decodeFromString<Map<String, String>>(source.readText()).toMutableMap()
    }

    private fun keyFor(position: Long): String {
        require(position >= 0L)
        val part = parts.lastOrNull { it.startOffsetMs <= position } ?: return position.toString()
        return "part:${part.partId}:${position - part.startOffsetMs}"
    }

    private fun positionOf(key: String): Long? {
        if (!key.startsWith("part:")) return key.toLong().also { require(it >= 0L) }
        val anchor = key.removePrefix("part:")
        val id = anchor.substringBeforeLast(':', "")
        require(id.isNotEmpty())
        val local = anchor.substringAfterLast(':').toLong().also { require(it >= 0L) }
        // A still-open sheet can lack a newly imported part. Preserve that mark verbatim.
        return offsets[id]?.let { Math.addExact(it, local) }
    }

    private fun project(marks: Map<String, String>): Map<Long, String> {
        val visible = sortedMapOf<Long, String>()
        marks.forEach { (key, label) ->
            val position = positionOf(key) ?: return@forEach
            require(visible.put(position, label) == null)
        }
        return visible
    }

    fun read(): Map<Long, String> = project(readKeys())

    /** Anchor with the old offsets. Both the pre- and post-commit timelines can read this file. */
    fun anchorLegacyMarks() = synchronized(writeLock) {
        val marks = readKeys()
        if (marks.keys.any { !it.startsWith("part:") }) {
            val anchored = marks.mapKeys { (key, _) ->
                if (key.startsWith("part:")) key else keyFor(key.toLong())
            }
            require(anchored.size == marks.size && project(anchored) == project(marks))
            publish(anchored)
        }
    }

    fun edit(positionMs: Long, name: String?): Map<Long, String> = synchronized(writeLock) {
        require(positionMs >= 0L)
        val marks = readKeys()
        val before = project(marks)
        val oldKey = marks.keys.firstOrNull { positionOf(it) == positionMs }
        if (oldKey != null) marks.remove(oldKey)
        if (name != null) {
            marks[keyFor(positionMs)] = name.trim().also { require(it.length <= 100) }
        } else if (oldKey == null) {
            return@synchronized before
        }
        val after = project(marks)
        publish(marks)
        after
    }

    private fun publish(marks: Map<String, String>) {
        // Never recreate a deleted audiobook directory. Publish only a complete replacement.
        val target = file
        val temp = File.createTempFile("bookmarks-", ".tmp", requireNotNull(target.parentFile))
        try {
            temp.outputStream().use { stream ->
                stream.write(Json.encodeToString(marks).encodeToByteArray())
                stream.fd.sync()
            }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    // The import transaction and bookmark dispatcher can reach the same file independently.
    private companion object {
        val writeLock = Any()
    }
}

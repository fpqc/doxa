package io.github.fpqc.doxa.audiobook

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * A position is the absolute Media3 book timeline in milliseconds, never the offset in a part.
 * Keep marks beside the imported parts so adding a part retains them and deleting the private
 * book directory (AudiobookImporter.delete or a library reset) removes them with the book.
 */
internal class AudiobookBookmarkStore(private val filesDir: File, private val bookId: String) {
    private val file: File
        get() {
            require(bookId.isNotBlank() && bookId != "." && bookId != ".." && '/' !in bookId && '\\' !in bookId)
            return File(filesDir, "audiobooks/$bookId/bookmarks.json")
        }

    fun read(): Map<Long, String> {
        val source = file
        if (Files.notExists(source.toPath())) return emptyMap()
        val marks = Json.decodeFromString<Map<Long, String>>(source.readText())
        require(marks.keys.all { it >= 0L })
        return marks.toSortedMap()
    }

    /** Called on the single bookmark dispatcher. Read before writing to preserve newer edits. */
    fun edit(positionMs: Long, name: String?): Map<Long, String> {
        require(positionMs >= 0L)
        val marks = read().toSortedMap()
        if (name == null) {
            if (marks.remove(positionMs) == null) return marks
        } else {
            marks[positionMs] = name.trim().also { require(it.length <= 100) }
        }

        // Never recreate a deleted audiobook directory. Publish only a complete replacement.
        val target = file
        val temp = File.createTempFile("bookmarks-", ".tmp", requireNotNull(target.parentFile))
        try {
            temp.outputStream().use { stream ->
                stream.write(Json.encodeToString<Map<Long, String>>(marks).encodeToByteArray())
                stream.fd.sync()
            }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
        return marks
    }
}

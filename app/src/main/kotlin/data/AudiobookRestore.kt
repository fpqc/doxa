package io.github.fpqc.doxa.data

import androidx.room.withTransaction
import java.io.File

/** Android transfers the audio directory relative to filesDir, but Room stores absolute paths. */
internal suspend fun restoreTransferredAudiobooks(database: AppDatabase, filesDir: File) {
    val dao = database.audiobookDao()
    val root = File(filesDir, "audiobooks")
    if (!root.isDirectory || filesDir.name != "files") return
    val packageName = filesDir.parentFile?.name ?: return
    for (id in dao.possibleTransfers(root.absolutePath + "/")) {
        if (id.isBlank() || id == "." || id == ".." || '/' in id) continue
        val row = dao.findById(id) ?: continue
        val paths = buildSet {
            add(row.audiobook.filePath)
            row.audiobook.coverPath?.let { add(it) }
            row.parts.forEach { add(it.filePath) }
        }
        val moves = paths.mapNotNull { path ->
            // Match the exact original package, book and leaf without probing another profile.
            val source = File(path)
            if (source.name in setOf("", ".", "..")) return@mapNotNull null
            val suffix = "$packageName/files/audiobooks/$id/${source.name}"
            val userRoot = path.removeSuffix("/$suffix")
            if (!AndroidBackupRestoreCoordinator.androidUserRoot.matches(userRoot)) return@mapNotNull null
            val target = File(root, "$id/${source.name}")
            if (path == target.absolutePath || !target.isFile) return@mapNotNull null
            val expected = File(filesDir.canonicalFile, "audiobooks/$id/${source.name}")
            if (target.canonicalFile != expected) return@mapNotNull null
            path to target.absolutePath
        }
        // Recheck each old path in SQL so a concurrent import or playback save is preserved.
        if (moves.isNotEmpty()) database.withTransaction {
            for ((source, target) in moves) {
                dao.restoreAudioPath(id, source, target)
                dao.restoreCoverPath(id, source, target)
                dao.restorePartPath(id, source, target)
            }
        }
    }
}

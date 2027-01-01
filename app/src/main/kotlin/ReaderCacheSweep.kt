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
import io.github.fpqc.doxa.epub.ImportedFileCache
import io.github.fpqc.doxa.shared.AndroidShareArtifactManager
import java.io.File
import java.util.concurrent.TimeUnit
import timber.log.Timber

internal const val OPDS_STREAM_CACHE_PREFIX = "opds_stream_"

/** Called once by the deferred startup job on IO. Never scan the library for a scratch-only cache. */
internal suspend fun sweepOrphanedCache(context: Context, graph: AndroidAppGraph) {
    val cache = context.cacheDir
    if (!cache.exists()) return

    val maxAge = TimeUnit.HOURS.toMillis(1)
    val cutoff = System.currentTimeMillis() - maxAge
    val targets = CacheSweepTargets(cache.listFiles().orEmpty())
    val ids = if (targets.needsLibraryIds) graph.bookStore.getAllBookIdsForMaintenance() else emptySet()
    ImportedFileCache.deleteStaleTemporaryBookDirs(context, maxAge)
    AndroidShareArtifactManager.sweep(context).takeIf { it > 0 }?.let {
        Timber.d("Sweeper cleaned $it expired share artifacts")
    }
    graph.bookArtifactStore.pruneCoverCache().takeIf { it > 0 }?.let {
        Timber.d("Sweeper pruned $it orphaned cover files")
    }
    targets.prune(ids, cutoff)
    val legacy = File(cache, "extracted_epubs")
    if (legacy.exists()) legacy.deleteRecursively()
}

/**
 * Subtract live names from the cache snapshot. Building two full sets of library names and
 * hashes before reclaiming any space caused an OOM on a 256 MB heap. Keep this one-shot
 * index proportional to cached entries, even if the library contains thousands of books.
 */
internal class CacheSweepTargets(private val entries: Array<out File>) {
    private val books = HashSet<String>()
    private val streams = HashSet<String>()

    init {
        for (file in entries) {
            val name = file.name
            when {
                ImportedFileCache.isActiveBookDir(name) -> books.add(name)
                name.startsWith(OPDS_STREAM_CACHE_PREFIX) -> streams.add(name.removePrefix(OPDS_STREAM_CACHE_PREFIX))
            }
        }
    }

    val needsActiveBookDirs get() = books.isNotEmpty()
    val needsStreamHashes get() = streams.isNotEmpty()
    val needsLibraryIds get() = needsActiveBookDirs || needsStreamHashes

    fun prune(ids: Set<String>, cutoff: Long) {
        books.removeAll { it.removePrefix("imported_file_") in ids }
        for (id in ids) {
            if (!needsLibraryIds) break
            if (needsActiveBookDirs) books.remove(ImportedFileCache.activeBookDirName(id))
            if (needsStreamHashes) streams.remove(id.hashCode().toString())
        }

        for (file in entries) {
            val name = file.name
            val expired = when {
                name.startsWith("temp_") || name.startsWith("sync_bundle_") || name in books ->
                    file.lastModified() < cutoff
                name.startsWith(OPDS_STREAM_CACHE_PREFIX) -> name.removePrefix(OPDS_STREAM_CACHE_PREFIX) in streams
                else -> false
            }
            if (expired && file.deleteRecursively()) Timber.d("Sweeper cleaned orphaned cache: $name")
        }
    }
}

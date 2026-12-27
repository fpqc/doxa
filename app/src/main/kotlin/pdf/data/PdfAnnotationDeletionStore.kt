package io.github.fpqc.doxa.pdf.data

import android.content.Context
import io.github.fpqc.doxa.data.AndroidBookArtifactPaths
import io.github.fpqc.doxa.data.withSidecarIoLock
import io.github.fpqc.doxa.data.writeJsonAtomically
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationSidecarCodec
import java.io.File

/**
 * Shared tombstone store for all PDF annotation kinds.
 *
 * Ink, text boxes and highlights live in separate artifact files, but folder sync merges them as
 * one annotation collection. Keeping the tombstones in one length-bounded file lets every
 * repository record deletions without coupling the repositories to each other.
 */
internal object PdfAnnotationDeletionStore {

    fun file(context: Context, bookId: String): File {
        val dir = File(context.filesDir, "annotations")
        if (!dir.exists()) dir.mkdirs()
        // Length-bounded: raw titles can exceed the 255-byte filename limit.
        return File(
            dir,
            AndroidBookArtifactPaths.sidecarName(
                prefix = "deleted_annotation_",
                sanitizedId = bookId.replace("/", "_"),
                stableKey = bookId,
            ),
        )
    }

    fun read(context: Context, bookId: String): Map<String, Long> {
        val file = file(context, bookId)
        return file.withSidecarIoLock {
            if (file.isFile) {
                SharedPdfAnnotationSidecarCodec.annotationDeletionsFromJson(file.readText())
            } else {
                emptyMap()
            }
        }
    }

    fun record(
        context: Context,
        bookId: String,
        annotationIds: Collection<String>,
        deletedAt: Long,
    ) {
        val ids = annotationIds.mapNotNull { it.takeIf(String::isNotBlank) }.toSet()
        if (ids.isEmpty()) return
        merge(context, bookId, ids.associateWith { deletedAt })
    }

    /** A peer may not know about deletions made offline on this device. */
    fun merge(
        context: Context,
        bookId: String,
        incoming: Map<String, Long>,
        timestamp: Long? = null,
    ): Map<String, Long> {
        val file = file(context, bookId)
        return file.withSidecarIoLock {
            val existing = read(context, bookId)
            if (incoming.isEmpty()) return@withSidecarIoLock existing
            val next = existing.toMutableMap()
            incoming.forEach { (id, time) -> next[id] = maxOf(next[id] ?: 0L, time) }
            if (existing != next) {
                val previousTime = file.lastModified()
                file.writeJsonAtomically(SharedPdfAnnotationSidecarCodec.annotationDeletionsJson(next))
                if (timestamp != null && timestamp > 0) file.setLastModified(maxOf(previousTime, timestamp))
            }
            next
        }
    }

    fun replace(context: Context, bookId: String, deletions: Map<String, Long>, timestamp: Long?) {
        val file = file(context, bookId)
        file.withSidecarIoLock {
            if (deletions.isEmpty()) {
                if (file.exists()) file.delete()
                return@withSidecarIoLock
            }
            val json = SharedPdfAnnotationSidecarCodec.annotationDeletionsJson(deletions)
            if (!file.isFile || file.readText() != json) {
                file.writeJsonAtomically(json)
            }
            timestamp?.takeIf { it > 0L }?.let(file::setLastModified)
        }
    }
}

package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.opds.OpdsStreamReference
import io.github.fpqc.doxa.shared.opds.SharedOpdsStreamRequest
import java.io.File
import java.io.IOException
import java.security.MessageDigest

// Keep the outer book directory for MainViewModel's cache sweeper. Its hashCode is
// not unique across books or catalogs, so key the page by the complete OPDS request.
internal fun comicStreamPageFile(directory: File, reference: OpdsStreamReference, index: Int): File {
    val uri = SharedOpdsStreamRequest.buildResourceUri(reference, index)
    val key = MessageDigest.getInstance("SHA-256").digest(uri.toByteArray()).toHexString()
    return File(directory, "page_$key.img")
}

internal fun <T : Any> loadComicStreamPage(
    file: File,
    decode: (ByteArray) -> T?,
    fetch: () -> ByteArray?,
): T? {
    val cached = try {
        file.readBytes()
    } catch (_: IOException) {
        null
    }
    if (cached != null && cached.isNotEmpty()) decode(cached)?.let { return it }

    // A proxy may return a login form with HTTP 200. Never persist an undecodable
    // response, and retry from the server if an existing page is damaged.
    val bytes = fetch()?.takeIf { it.isNotEmpty() } ?: return null
    val page = decode(bytes) ?: return null
    try {
        val temp = File.createTempFile("page_", ".tmp", file.parentFile)
        try {
            temp.writeBytes(bytes)
            temp.renameTo(file)
        } finally {
            temp.delete()
        }
    } catch (_: IOException) {
        // Rendering a valid page must not depend on remaining cache space.
    }
    return page
}

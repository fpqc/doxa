package io.github.fpqc.doxa.opds

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import io.github.fpqc.doxa.data.RecentFileDao
import io.github.fpqc.doxa.shared.opds.OpdsStreamReference
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException
import java.util.UUID

/** Template URLs may be signed. Room holds only the book identity and a device-local lookup. */
internal class OpdsStreamVault(
    context: Context,
    private val cipher: OpdsCryptor = OpdsCipher("doxa.opds.stream.v1"),
) {
    private val root = File(context.noBackupFilesDir, "opds-stream-v1")

    private fun file(uri: Uri): AtomicFile {
        require(uri.scheme == "opds-pse" && uri.authority == "stream" && uri.getQueryParameter("url") == null)
        val ref = requireNotNull(uri.getQueryParameter("ref"))
        require(UUID.fromString(ref).toString() == ref)
        return AtomicFile(File(root,ref))
    }

    private fun reference(uri: Uri, template: String): OpdsStreamReference {
        require(uri.scheme == "opds-pse" && uri.authority == "stream" && template.isNotBlank())
        val count = requireNotNull(uri.getQueryParameter("count")?.toIntOrNull())
        require(count > 0)
        return OpdsStreamReference(requireNotNull(uri.getQueryParameter("id")),count,template,uri.getQueryParameter("catalogId"))
    }

    fun resolve(uri: Uri): OpdsStreamReference = try {
        reference(uri,cipher.open(file(uri).readFully().decodeToString(),uri.toString()))
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        // The viewer logs thrown errors. Never attach a URL, payload or decoder exception.
        throw IOException("Saved stream unavailable on this device. Open the book from its OPDS catalog again.")
    }

    private fun seal(stream: OpdsStreamReference): Uri {
        require(stream.count > 0 && stream.urlTemplate.isNotBlank())
        val uri = Uri.Builder().scheme("opds-pse").authority("stream")
            .appendQueryParameter("id",stream.id)
            .appendQueryParameter("count",stream.count.toString())
            .apply { stream.catalogId?.let { appendQueryParameter("catalogId",it) } }
            .appendQueryParameter("ref",UUID.randomUUID().toString()).build()
        val bytes = cipher.seal(stream.urlTemplate,uri.toString()).encodeToByteArray()
        val target = file(uri)
        val output = target.startWrite()
        try {
            output.write(bytes)
            output.fd.sync()
            target.finishWrite(output)
        } catch (failure: Throwable) {
            target.failWrite(output)
            throw failure
        }
        check(resolve(uri) == stream)
        return uri
    }

    /** A fresh catalog tap can rebind an expired link, including after a device restore. */
    suspend fun fromCatalog(dao: RecentFileDao, stream: OpdsStreamReference): Uri {
        val current = dao.getFileByBookId(stream.id) ?: return seal(stream)
        val old = Uri.parse(requireNotNull(current.uriString))
        require(old.scheme == "opds-pse" && old.authority == "stream" &&
            old.getQueryParameter("id") == stream.id && old.getQueryParameter("catalogId") == stream.catalogId)
        if (old.getQueryParameter("ref") != null) {
            val existing = try { resolve(old) } catch (_: IOException) { null }
            if (existing == stream) return old
        }
        val replacement = seal(stream)
        check(dao.replaceStreamUri(stream.id,old.toString(),replacement.toString()) == 1)
        return replacement
    }

    suspend fun upgrade(dao: RecentFileDao, id: String, legacy: Uri): Uri {
        require(legacy.getQueryParameter("ref") == null)
        val stream = reference(legacy,requireNotNull(legacy.getQueryParameter("url")))
        require(stream.id == id)
        val replacement = seal(stream)
        if (dao.replaceStreamUri(id,legacy.toString(),replacement.toString()) == 1) return replacement
        // A concurrent catalog open or startup repair may already have won.
        val current = Uri.parse(requireNotNull(dao.getFileByBookId(id)?.uriString))
        val live = resolve(current)
        check(live.id == id && live.catalogId == stream.catalogId)
        return current
    }

    suspend fun migrate(dao: RecentFileDao): Boolean {
        var complete = true
        for (row in dao.legacyStreams()) {
            try {
                upgrade(dao,row.bookId,Uri.parse(row.uriString))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                complete = false
            }
        }
        return complete
    }
}

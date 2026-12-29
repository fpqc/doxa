@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.github.fpqc.doxa.shared.ios

import io.github.fpqc.doxa.shared.libarchive.ARCHIVE_OK
import io.github.fpqc.doxa.shared.libarchive.archive_error_string
import io.github.fpqc.doxa.shared.libarchive.archive_entry_free
import io.github.fpqc.doxa.shared.libarchive.archive_entry_new
import io.github.fpqc.doxa.shared.libarchive.archive_entry_set_filetype
import io.github.fpqc.doxa.shared.libarchive.archive_entry_set_pathname
import io.github.fpqc.doxa.shared.libarchive.archive_entry_set_perm
import io.github.fpqc.doxa.shared.libarchive.archive_entry_set_size
import io.github.fpqc.doxa.shared.libarchive.archive_write_close
import io.github.fpqc.doxa.shared.libarchive.archive_write_data
import io.github.fpqc.doxa.shared.libarchive.archive_write_free
import io.github.fpqc.doxa.shared.libarchive.archive_write_header
import io.github.fpqc.doxa.shared.libarchive.archive_write_new
import io.github.fpqc.doxa.shared.libarchive.archive_write_open_filename
import io.github.fpqc.doxa.shared.libarchive.archive_write_set_format_zip
import io.github.fpqc.doxa.shared.libarchive.archive_write_zip_set_compression_deflate
import io.github.fpqc.doxa.shared.libarchive.archive_write_zip_set_compression_store
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import io.github.fpqc.doxa.shared.libarchive.AE_IFREG

internal fun writeIosZipArchive(
    destinationPath: String,
    orderedEntries: List<String>,
    bytesForPath: (String) -> ByteArray?,
) {
    val writer = archive_write_new() ?: error("Could not create EPUB ZIP writer.")
    try {
        checkArchiveResult(archive_write_set_format_zip(writer), writer, "configure EPUB ZIP writer")
        // archive_write_set_options only accepts ARCHIVE_STATE_NEW (before open).
        // Per-entry compression must use the zip-specific setters, which allow
        // HEADER/DATA so mimetype can stay STORED while other entries DEFLATE.
        checkArchiveResult(
            archive_write_zip_set_compression_store(writer),
            writer,
            "configure EPUB ZIP compression",
        )
        checkArchiveResult(
            archive_write_open_filename(writer, destinationPath),
            writer,
            "open rewritten EPUB",
        )
        orderedEntries.forEach { path ->
            checkArchiveResult(
                if (path == "mimetype") {
                    archive_write_zip_set_compression_store(writer)
                } else {
                    archive_write_zip_set_compression_deflate(writer)
                },
                writer,
                "configure EPUB ZIP entry compression",
            )
            val bytes = bytesForPath(path) ?: error("EPUB ZIP entry is unreadable: $path")
            val entry = archive_entry_new() ?: error("Could not create EPUB ZIP entry.")
            try {
                archive_entry_set_pathname(entry, path)
                archive_entry_set_filetype(entry, AE_IFREG.toUInt())
                archive_entry_set_perm(entry, 0x1A4.toUShort())
                archive_entry_set_size(entry, bytes.size.toLong())
                checkArchiveResult(archive_write_header(writer, entry), writer, "write EPUB ZIP entry header")
                if (bytes.isNotEmpty()) {
                    val written = bytes.usePinned { pinned ->
                        archive_write_data(writer, pinned.addressOf(0), bytes.size.convert())
                    }
                    require(written == bytes.size.toLong()) {
                        "Could not write the complete EPUB ZIP entry: $path"
                    }
                }
            } finally {
                archive_entry_free(entry)
            }
        }
        checkArchiveResult(archive_write_close(writer), writer, "close rewritten EPUB")
    } finally {
        archive_write_free(writer)
    }
}

private fun checkArchiveResult(result: Int, archive: kotlinx.cinterop.CPointer<cnames.structs.archive>, action: String) {
    if (result >= ARCHIVE_OK) return
    val detail = archive_error_string(archive)?.toKString()
    error("Could not $action${detail?.let { ": $it" }.orEmpty()}")
}

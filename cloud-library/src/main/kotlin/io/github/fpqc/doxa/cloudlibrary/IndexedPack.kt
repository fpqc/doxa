package io.github.fpqc.doxa.cloudlibrary

import com.jcraft.jsch.ChannelSftp
import java.io.*
import java.security.MessageDigest

private const val RECORD_BYTES = 48
private const val MAX_RECORDS = 100_000

internal data class PackEntry(val id: String, val offset: Long, val size: Long)

internal fun parseIndex(data: ByteArray, key: String, packSize: Long): List<PackEntry> {
    if (data.size !in RECORD_BYTES..MAX_RECORDS * RECORD_BYTES || data.size % RECORD_BYTES != 0 ||
        MessageDigest.getInstance("SHA-256").digest(data).hexDigest() != key) throw LibraryConflict()
    val input = DataInputStream(data.inputStream())
    var end = 0L
    val names = hashSetOf<String>()
    val entries = List(data.size / RECORD_BYTES) {
        val id = ByteArray(32).also(input::readFully).hexDigest()
        val offset = input.readLong()
        val size = input.readLong()
        if (!names.add(id) || offset != end || size <= 0 || size > packSize - end) throw LibraryConflict()
        end += size
        PackEntry(id, offset, size)
    }
    if (end != packSize) throw LibraryConflict()
    return entries
}

/** Experimental read-only fixture. Combine adjacent entries without requesting a new handle. */
internal suspend fun ChannelSftp.streamPack(
    books: List<RemoteBook>, primary: RemoteLibrary, consume: suspend (RemoteLibrary, Int) -> Unit,
): Boolean {
    val dir = "$V2/packs"
    if (!directory(dir)) return false
    val key = ls(dir).filter { it.attrs.isReg && it.filename.matches(Regex("[a-f0-9]{64}\\.idx")) }
        .singleOrNull()?.filename?.removeSuffix(".idx") ?: return false
    val info = lstat("$dir/$key.idx")
    val content = "$dir/$key.pack"
    val blob = lstat(content)
    if (!info.isReg || !blob.isReg || info.size !in 1L..(MAX_RECORDS * RECORD_BYTES).toLong()) throw LibraryConflict()
    val data = ByteArray(info.size.toInt())
    DataInputStream(get("$dir/$key.idx")).use { it.readFully(data) }
    val entries = parseIndex(data, key, blob.size).associateBy { it.id }
    val order = books.indices.sortedBy { entries[books[it].id]?.offset }
    if (books.any { entries[it.id]?.size != it.size }) return false
    var cursor = 0
    while (cursor < order.size) {
        var offset = entries.getValue(books[order[cursor]].id).offset
        get(content, null, offset).use { input ->
            while (cursor < order.size) {
                val i = order[cursor]
                val expected = books[i]
                if (entries.getValue(expected.id).offset != offset) break
                var used = false
                consume(object : RemoteLibrary by primary {
                    override fun download(book: RemoteBook, destination: File, progress: (Long) -> Unit) {
                        if (used || book != expected) throw LibraryConflict()
                        used = true
                        publishDownload(destination, book, progress, MemberInput(input, book.size))
                    }
                }, i)
                check(used)
                offset += expected.size
                cursor++
            }
        }
    }
    return true
}

internal class MemberInput(input: InputStream, private var left: Long) : FilterInputStream(input) {
    override fun read(): Int {
        if (left == 0L) return -1
        val value = super.read()
        if (value < 0) throw EOFException()
        left--
        return value
    }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (left == 0L) return -1
        val n = super.read(b, off, minOf(left, len.toLong()).toInt())
        if (n < 0) throw EOFException()
        left -= n
        return n
    }
}

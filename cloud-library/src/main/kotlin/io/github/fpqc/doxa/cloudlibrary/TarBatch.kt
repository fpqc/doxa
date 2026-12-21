package io.github.fpqc.doxa.cloudlibrary

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import java.io.*
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream

enum class BulkDownload { SFTP, TAR, TAR_GZIP, PACK }

internal fun RemoteBook.objectPath() = "$V2/objects/" + id.take(2) + "/" + id.drop(2)

private fun checkArchive(ok: Boolean) {
    if (!ok) throw LibraryConflict()
}

/** Accept only the ordered, flat set of ordinary USTAR files we requested. Never extract a path. */
internal class TarReader(source: InputStream) {
    private val input = DataInputStream(source)
    private val block = ByteArray(512)

    private fun octal(offset: Int, length: Int): Long {
        val field = String(block, offset, length, Charsets.US_ASCII).trim(' ', '\u0000')
        checkArchive(field.isNotEmpty() && field.all { it in '0'..'7' })
        return field.toLong(8)
    }

    private fun zeroes(n: Int) {
        input.readFully(block, 0, n)
        checkArchive((0 until n).all { block[it] == 0.toByte() })
    }

    fun download(book: RemoteBook, file: File, progress: (Long) -> Unit) {
        input.readFully(block)
        val checksum = octal(148, 8)
        block.fill(32, 148, 156)
        checkArchive(block.sumOf { it.toLong() and 255L } == checksum)
        checkArchive(block.copyOfRange(0, 100).contentEquals(book.objectPath().encodeToByteArray().copyOf(100)))
        checkArchive(block[156] == '0'.code.toByte() && octal(124, 12) == book.size)
        checkArchive((157..256).all { block[it] == 0.toByte() } && (345..511).all { block[it] == 0.toByte() })
        checkArchive(String(block, 257, 8, Charsets.US_ASCII) == "ustar\u000000")
        val member = MemberInput(input, book.size)
        publishDownload(file, book, progress, member) {
            zeroes(((512 - book.size % 512) % 512).toInt())
        }
    }

    fun finish() {
        zeroes(512)
        zeroes(512)
        var padding = 0
        while (true) {
            val value = input.read()
            if (value < 0) break
            checkArchive(value == 0 && ++padding <= 65536)
        }
        checkArchive(padding % 512 == 0)
    }
}

// Both the absolute SFTP directory and the validated object list travel on stdin.
private const val PREFIX = "IFS= read -r root && cd \"\$root\" && tar --format=ustar --no-recursion "

// The SSH reader and the suspending consumer need not stay on the same JVM threads.
// Copy each packet before JSch reuses it. Limit queued data and wake both ends on close.
private class PacketStream : InputStream() {
    private val packets = ArrayBlockingQueue<ByteArray>(64)
    @Volatile private var closed = false
    @Volatile private var eof = false
    private var packet = ByteArray(0)
    private var position = 0

    val sink = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len == 0) return
            val copy = b.copyOfRange(off, off + len)
            while (!closed) if (packets.offer(copy, 200, TimeUnit.MILLISECONDS)) return
            throw IOException("Stream closed")
        }
        override fun close() { eof = true }
    }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
    }

    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (position == packet.size) {
            if (closed) throw EOFException("SSH stream closed")
            if (eof && packets.isEmpty()) return -1
            packet = packets.poll(50, TimeUnit.MILLISECONDS) ?: continue
            position = 0
        }
        val n = minOf(length, packet.size - position)
        packet.copyInto(bytes, offset, position, position + n)
        position += n
        return n
    }

    override fun close() { closed = true }
}

private suspend fun Session.execTar(
    command: String, request: String, receive: suspend (InputStream) -> Unit,
) = coroutineScope {
    val channel = openChannel("exec") as ChannelExec
    val lastRead = AtomicLong(System.nanoTime())
    val stream = PacketStream()
    val guard = launch(Dispatchers.IO) {
        try {
            while (isActive) {
                delay(5000)
                if (System.nanoTime() - lastRead.get() > 45_000_000_000L) break
            }
        } finally {
            stream.close()
            channel.disconnect()
        }
    }
    try {
        // JSch replenishes credit below half the advertised window. Allow 2 MiB
        // in flight during a window update without growing the packet queue.
        channel.setLocalWindowSizeMax(4 * 1024 * 1024)
        channel.setCommand(command)
        channel.setInputStream(request.byteInputStream())
        channel.setOutputStream(stream.sink)
        channel.connect(20_000)
        val timed = object : FilterInputStream(stream) {
            override fun read(b: ByteArray, off: Int, len: Int): Int =
                super.read(b, off, len).also { lastRead.set(System.nanoTime()) }
        }
        timed.buffered(65536).use { receive(it) }
        while (!channel.isClosed && channel.exitStatus < 0) delay(10)
        if (channel.exitStatus != 0) throw IOException("Remote tar failed")
    } finally {
        stream.close()
        guard.cancel()
        channel.disconnect()
    }
}

internal suspend fun Session.streamBooks(
    folder: String, descriptor: Descriptor, books: List<RemoteBook>, mode: BulkDownload,
    primary: RemoteLibrary, consume: suspend (RemoteLibrary, Int) -> Unit,
): Boolean {
    if (books.any { it.size > 8_589_934_591L } || books.distinctBy { it.id }.size != books.size) return false
    val command = PREFIX + if (mode == BulkDownload.TAR_GZIP) "-czf" else "-cf"
    try {
        execTar("$command /dev/null -T /dev/null && cat doxa-v2/library.json", "$folder\n") { input ->
            val data = ByteArray(4097)
            var n = 0
            while (n < data.size) {
                val count = input.read(data, n, data.size - n)
                if (count < 0) break
                n += count
            }
            if (n == 0 || n == data.size) throw IOException("Unavailable archive endpoint")
            checkArchive(Json.decodeFromString<Descriptor>(String(data, 0, n, Charsets.UTF_8)) == descriptor)
        }
    } catch (e: Exception) {
        if (e is LibraryConflict || !isConnected || e !is IOException && e !is JSchException) throw e
        return false
    }
    val request = books.joinToString("\n", "$folder\n", "\n") { it.objectPath() }
    execTar("$command - -T -", request) { raw ->
        val gzip = if (mode == BulkDownload.TAR_GZIP) GZIPInputStream(raw, 65536) else null
        gzip.use {
            val reader = TarReader(gzip ?: raw)
            for ((i, expected) in books.withIndex()) {
                currentCoroutineContext().ensureActive()
                var used = false
                consume(object : RemoteLibrary by primary {
                    override fun download(book: RemoteBook, destination: File, progress: (Long) -> Unit) {
                        checkArchive(!used && book == expected)
                        used = true
                        reader.download(book, destination, progress)
                    }
                }, i)
                checkArchive(used)
            }
            reader.finish()
        }
    }
    return true
}

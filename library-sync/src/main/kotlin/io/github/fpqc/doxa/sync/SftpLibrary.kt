package io.github.fpqc.doxa.sync

import com.jcraft.jsch.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private val digestName = Regex("[0-9a-f]{64}")
private const val MAX_METADATA = 32768
private const val TIMEOUT = 20000

@Serializable
data class RemoteBook(val id: String, val name: String, val title: String?, val author: String?, val format: String, val size: Long) {
    init {
        require(digestName.matches(id) && size > 0)
        require(name.isNotBlank() && name.none { it.isISOControl() || it in "/\\" })
        require(format.matches(Regex("[A-Z0-9]{1,12}")))
    }
}

interface RemoteLibrary {
    fun catalog(): List<RemoteBook>
    fun upload(book: RemoteBook, input: InputStream, progress: (Long) -> Unit)
    fun download(book: RemoteBook, destination: File, progress: (Long) -> Unit)
}

class UntrustedServer(val fingerprint: String) : IOException("Verify the server key")
class LibraryConflict : IOException("The remote book differs from the expected revision")

/** Reject unrecognized keys during key exchange, before sending authentication data. */
class SftpLibrary(
    private val host: String, private val port: Int, private val user: String,
    private val folder: String, private val pin: String?, private val password: String,
) {
    init {
        require(host.isNotBlank() && host.none { it.isWhitespace() || it in "/@" })
        require(port in 1..65535 && user.isNotBlank())
        require(folder.startsWith('/') && folder.split('/').none { it == ".." })
        require(folder.none { it.isISOControl() || it in "*?\\" })
    }

    fun <T> connect(action: (RemoteLibrary) -> T): T = open().use { action(it.primary) }

    fun open() = SftpConnection(folder, ::authenticate)

    private fun authenticate(): Session {
        val client = JSch()
        var refused: String? = null
        client.hostKeyRepository = object : HostKeyRepository by client.hostKeyRepository {
            override fun check(host: String, key: ByteArray): Int {
                val hash = MessageDigest.getInstance("SHA-256").digest(key)
                val actual = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hash)
                if (pin == actual) return HostKeyRepository.OK
                refused = actual
                return HostKeyRepository.CHANGED
            }
        }
        val session = client.getSession(user, host, port)
        try {
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", "password")
            session.setPassword(password.encodeToByteArray())
            session.timeout = TIMEOUT
            try {
                session.connect(TIMEOUT)
            } catch (e: JSchException) {
                refused?.let { throw UntrustedServer(it) }
                throw e
            }
            session.serverAliveInterval = 15_000
            session.serverAliveCountMax = 2
            return session
        } catch (e: Throwable) {
            session.disconnect()
            throw e
        }
    }
}

/** A single authenticated transport. Each worker owns one non-thread-safe channel. */
class SftpConnection internal constructor(
    private val folder: String,
    private val authenticate: () -> Session,
) : Closeable {
    private var session = authenticate()
    private val batch = Mutex()
    private var limit = 6
    private val channels = mutableListOf(primaryChannel())

    private fun primaryChannel(): SftpFiles = try {
        newChannel(TIMEOUT)
    } catch (e: Throwable) {
        session.disconnect()
        throw e
    }

    internal val primary: RemoteLibrary get() = channels.first()
    val connected: Boolean get() = session.isConnected && channels.all { it.connected }

    private fun newChannel(timeout: Int): SftpFiles {
        val channel = session.openChannel("sftp") as ChannelSftp
        try {
            // Bound outstanding reads per channel. Set before connect so the receive buffer matches.
            channel.bulkRequests = 4
            channel.connect(timeout)
            channel.cd(folder)
            return SftpFiles(channel)
        } catch (e: Throwable) {
            channel.disconnect()
            throw e
        }
    }

    private fun reconnect() {
        session.disconnect()
        session = authenticate()
        channels.clear()
        channels.add(primaryChannel())
    }

    private suspend fun workers(count: Int, consume: suspend (SftpFiles, Int) -> Unit) {
        if (count == 0) return
        while (channels.size < minOf(count, limit)) {
            currentCoroutineContext().ensureActive()
            try {
                channels.add(newChannel(5_000))
            } catch (e: JSchException) {
                // Some servers allow only one subsystem per SSH connection.
                if (!connected) {
                    // Some servers drop the entire session. No worker has started yet.
                    currentCoroutineContext().ensureActive()
                    reconnect()
                }
                limit = channels.size
            }
        }
        val next = AtomicInteger()
        coroutineScope {
            for (worker in channels.take(count)) launch {
                while (true) {
                    ensureActive()
                    val index = next.getAndIncrement()
                    if (index >= count) break
                    consume(worker, index)
                }
            }
        }
    }

    suspend fun catalog(): List<RemoteBook> = withContext(Dispatchers.IO) {
        batch.withLock {
            val names = channels.first().listNames()
            val result = arrayOfNulls<RemoteBook>(names.size)
            workers(names.size) { worker, index -> result[index] = worker.readBook(names[index]) }
            result.requireNoNulls().asList()
        }
    }

    suspend fun <T> transfer(
        items: List<T>,
        parallelDownloads: Boolean,
        consume: suspend (RemoteLibrary, T) -> Unit,
    ) = withContext(Dispatchers.IO) {
        batch.withLock {
            if (parallelDownloads) {
                val completed = BooleanArray(items.size)
                val lost = AtomicBoolean()
                workers(items.size) { worker, index ->
                    if (lost.get()) return@workers
                    try {
                        consume(worker, items[index])
                        completed[index] = true
                    } catch (_: LostDownload) {
                        // Let the other workers finish committing verified files.
                        lost.set(true)
                    }
                }
                if (lost.get()) {
                    ensureActive()
                    reconnect()
                    // Reduce pressure on a connection that failed under parallel load.
                    limit = 1
                    for (index in items.indices) {
                        ensureActive()
                        if (!completed[index]) consume(primary, items[index])
                    }
                }
            } else {
                for (item in items) {
                    ensureActive()
                    consume(primary, item)
                }
            }
        }
    }

    override fun close() = session.disconnect()
}

private class LostDownload(cause: Exception) : IOException(cause)

private class SftpFiles(private val channel: ChannelSftp) : RemoteLibrary {
    val connected: Boolean get() = channel.isConnected
    private val root = "doxa-v1"
    private fun attributes(path: String) = try {
        channel.lstat(path)
    } catch (e: SftpException) {
        if (e.id != ChannelSftp.SSH_FX_NO_SUCH_FILE) throw e
        null
    }

    private fun exists(path: String): Boolean {
        val attrs = attributes(path) ?: return false
        if (!attrs.isDir || attrs.isLink) throw LibraryConflict()
        return true
    }

    private fun read(path: String): RemoteBook {
        val attrs = channel.lstat("$path/book.json")
        if (!attrs.isReg || attrs.size !in 1L..MAX_METADATA.toLong()) throw LibraryConflict()
        val bytes = ByteArray(attrs.size.toInt())
        DataInputStream(channel.get("$path/book.json")).use { it.readFully(bytes) }
        val book = Json.decodeFromString<RemoteBook>(bytes.decodeToString())
        val data = channel.lstat("$path/content")
        if (!data.isReg || data.size != book.size || !path.endsWith("/" + book.id)) throw LibraryConflict()
        return book
    }

    override fun catalog(): List<RemoteBook> = listNames().map(::readBook)

    fun readBook(name: String) = read("$root/$name")

    fun listNames(): List<String> {
        if (!exists(root)) return emptyList()
        val names = mutableListOf<String>()
        channel.ls(root) { entry ->
            if (digestName.matches(entry.filename)) {
                if (!entry.attrs.isDir || entry.attrs.isLink) throw LibraryConflict()
                // Finish the directory listing before issuing other requests on the channel.
                names.add(entry.filename)
            }
            ChannelSftp.LsEntrySelector.CONTINUE
        }
        return names
    }

    override fun upload(book: RemoteBook, input: InputStream, progress: (Long) -> Unit) {
        val metadata = Json.encodeToString(book).encodeToByteArray()
        require(metadata.size <= MAX_METADATA)
        if (!exists(root)) channel.mkdir(root)
        val finalPath = "$root/" + book.id
        if (exists(finalPath)) {
            if (read(finalPath).size != book.size) throw LibraryConflict()
            verify(input, null, book, progress)
            channel.get("$finalPath/content").use { verify(it, null, book) {} }
            return
        }
        val stage = "$root/.upload-" + UUID.randomUUID()
        channel.mkdir(stage)
        try {
            channel.put("$stage/content").use { verify(input, it, book, progress) }
            channel.get("$stage/content").use { verify(it, null, book) {} }
            channel.put("$stage/book.json").use { it.write(metadata) }
            channel.rename(stage, finalPath)
        } catch (e: Exception) {
            // Only clean up this request's unpublished staging directory.
            for (name in listOf("content", "book.json")) runCatching { channel.rm("$stage/$name") }
            runCatching { channel.rmdir(stage) }
            throw e
        }
    }

    override fun download(book: RemoteBook, destination: File, progress: (Long) -> Unit) {
        try {
            downloadVerified(book, destination, progress)
        } catch (e: Exception) {
            if (e !is LibraryConflict && (e is IOException || e is SftpException) && !connected) {
                throw LostDownload(e)
            }
            throw e
        }
    }

    private fun downloadVerified(book: RemoteBook, destination: File, progress: (Long) -> Unit) {
        val path = "$root/" + book.id
        if (!exists(root) || !exists(path) || read(path) != book) throw LibraryConflict()
        val stage = File.createTempFile("doxa-", ".part", destination.absoluteFile.parentFile)
        try {
            channel.get("$path/content").use { input ->
                stage.outputStream().use { verify(input, it, book, progress) }
            }
            Files.move(stage.toPath(), destination.toPath(), ATOMIC_MOVE)
        } finally {
            stage.delete()
        }
    }
}

fun ByteArray.hexDigest(): String = joinToString("") { "%02x".format(it) }

private fun verify(input: InputStream, output: OutputStream?, book: RemoteBook, progress: (Long) -> Unit) {
    val hash = MessageDigest.getInstance("SHA-256")
    val bytes = ByteArray(65536)
    var count = 0L
    while (true) {
        val n = input.read(bytes)
        if (n < 0) break
        count += n
        if (count > book.size) throw LibraryConflict()
        hash.update(bytes, 0, n)
        output?.write(bytes, 0, n)
        progress(count)
    }
    if (count != book.size || hash.digest().hexDigest() != book.id) throw LibraryConflict()
}

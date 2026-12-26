package io.github.fpqc.doxa.cloudlibrary

import com.jcraft.jsch.*
import io.github.fpqc.doxa.cloudlibrary.v3.*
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
private const val SHARED_READS = 4
private const val SINGLE_READS = 256
private const val SINGLE_WINDOW = 16 * 1024 * 1024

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
    private val folder: String, private val pin: String?, private val password: String, private val privateKey: ByteArray? = null,
) {
    init {
        require(host.isNotBlank() && host.none { it.isWhitespace() || it in "/@" })
        require(port in 1..65535 && user.isNotBlank())
        require(folder.startsWith('/') && folder.split('/').none { it == ".." })
        require(folder.none { it.isISOControl() || it in "*?\\" })
    }

    fun <T> connect(action: (RemoteLibrary) -> T): T = open().use { action(it.primary) }

    fun open(cache: CatalogCache = CatalogCache()) = SftpConnection(folder, ::authenticate, cache)

    /** This path must never construct a legacy connection or open a subsystem on a forced key. */
    fun prepareRemote(bundle: HelperBundle, queue: TransferQueue, prior: ConnectionState? = null,
                      libraryId: String = prior?.binding?.libraryId ?: UUID.randomUUID().toString()): RemoteSetup {
        val ssh = authenticate()
        try {
            val binding = Binding(host, port, user, requireNotNull(pin), folder, libraryId)
            return RemoteSetup(JschHost(ssh), bundle, binding, prior, queue)
        } catch (e: Throwable) {
            ssh.disconnect()
            throw e
        }
    }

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
            if (privateKey == null) {
                session.setConfig("PreferredAuthentications", "password")
                session.setPassword(password.encodeToByteArray())
            } else {
                session.setConfig("PreferredAuthentications", "publickey")
                val bytes = privateKey.copyOf()
                val passphrase = password.takeIf { it.isNotEmpty() }?.encodeToByteArray()
                try {
                    client.addIdentity("Cloud Library", bytes, null, passphrase)
                } finally {
                    bytes.fill(0)
                    passphrase?.fill(0)
                }
            }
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
    cache: CatalogCache,
) : Closeable {
    private val index = cache.index
    private var checked = false
    val libraryId: String? get() = index.descriptor?.library
    val legacy: Boolean get() = index.legacy

    // Preserve v1 Android row keys across content revisions and across devices.
    fun rowKeys(): Map<String, String> = index.current?.records.orEmpty().mapNotNull {
        val book = it.book ?: return@mapNotNull null
        if (book.id == it.origin) null else book.id to it.origin
    }.toMap()
    private var session = authenticate()
    private val batch = Mutex()
    private var limit = 6
    private val channels = mutableListOf(primaryChannel())

    private fun primaryChannel(): SftpFiles = try {
        newChannel(TIMEOUT, primary = true)
    } catch (e: Throwable) {
        session.disconnect()
        throw e
    }

    internal val primary: RemoteLibrary get() = channels.first()
    val connected: Boolean get() = session.isConnected && channels.all { it.connected }

    private fun newChannel(timeout: Int, primary: Boolean = false): SftpFiles {
        val channel = session.openChannel("sftp") as ChannelSftp
        try {
            // The window is negotiated at open and JSch sizes its input pipe at connect.
            // Reserve the larger buffer only for the reusable primary channel.
            if (primary) channel.setLocalWindowSizeMax(SINGLE_WINDOW)
            channel.bulkRequests = if (primary) SINGLE_READS else SHARED_READS
            channel.connect(timeout)
            if (primary) channel.bulkRequests = SHARED_READS
            channel.cd(folder)
            require(channel.attrs("library.json") == null && channel.attrs("doxa-v3") == null) {
                "Use the v3 connection for this folder"
            }
            return SftpFiles(channel, index)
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
            val indexed = channels.first().indexed()
            checked = true
            if (indexed != null) return@withLock indexed
            val names = channels.first().listNames()
            val result = arrayOfNulls<RemoteBook>(names.size)
            workers(names.size) { worker, index -> result[index] = worker.readBook(names[index]) }
            result.requireNoNulls().asList()
        }
    }

    suspend fun revisions(): List<CatalogRevision> = withContext(Dispatchers.IO) {
        batch.withLock {
            channels.first().indexed()
            checkNotNull(index.current).records.map {
                CatalogRevision(checkNotNull(index.descriptor).library, it.uuid, it.revision, it.book)
            }
        }
    }

    /** Publish a new revision or an explicit tombstone. Retain old content for recovery. */
    suspend fun revise(base: CatalogRevision, book: RemoteBook?, data: InputStream?) = withContext(Dispatchers.IO) {
        batch.withLock { channels.first().revise(base, book, data) }
    }

    /** Read back the current remote bytes before giving up a local copy. */
    suspend fun verifyCopy(book: RemoteBook) = withContext(Dispatchers.IO) {
        batch.withLock { channels.first().verifyCopy(book) }
    }

    suspend fun deletePermanently(base: CatalogRevision) = withContext(Dispatchers.IO) {
        batch.withLock { channels.first().deletePermanently(base) }
    }

    internal suspend fun compact() = withContext(Dispatchers.IO) {
        batch.withLock { channels.first().compact() }
    }

    suspend fun migrate(temp: File) = withContext(Dispatchers.IO) {
        batch.withLock { channels.first().migrate(temp) }
    }

    /** Return true only for a complete stream. Retry interrupted reads via SFTP once. */
    suspend fun <T> downloadBatch(
        items: List<T>, books: List<RemoteBook>, mode: BulkDownload,
        consume: suspend (RemoteLibrary, T) -> Unit,
    ): Boolean {
        val done = BooleanArray(items.size)
        try {
            if (stream(items.indices.toList(), books, mode) { worker, i ->
                    consume(worker, items[i])
                    done[i] = true
                }) return true
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            if (e is LibraryConflict || done.all { it } || e !is EOFException && connected) throw e
            withContext(Dispatchers.IO) {
                batch.withLock {
                    reconnect()
                    checked = false
                }
            }
        }
        transfer(items.filterIndexed { i, _ -> !done[i] }, true, consume)
        return false
    }

    internal suspend fun <T> stream(
        items: List<T>, books: List<RemoteBook>, mode: BulkDownload,
        consume: suspend (RemoteLibrary, T) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        batch.withLock {
            require(items.size == books.size)
            if (items.size < 2 || mode == BulkDownload.SFTP) return@withLock false
            if (!checked) {
                channels.first().indexed()
                checked = true
            }
            val descriptor = index.descriptor ?: return@withLock false
            val known = checkNotNull(index.current).records.mapNotNull { it.book }.toHashSet()
            if (!known.containsAll(books)) throw LibraryConflict()
            if (mode == BulkDownload.PACK) {
                val reader = session.openChannel("sftp") as ChannelSftp
                try {
                    reader.bulkRequests = 64
                    reader.connect(TIMEOUT)
                    reader.cd(folder)
                    return@withLock reader.streamPack(books, primary) { library, i -> consume(library, items[i]) }
                } finally {
                    reader.disconnect()
                }
            }
            session.streamBooks(folder, descriptor, books, mode, primary) { library, i ->
                consume(library, items[i])
            }
        }
    }

    suspend fun <T> transfer(
        items: List<T>,
        parallelDownloads: Boolean,
        consume: suspend (RemoteLibrary, T) -> Unit,
    ) = withContext(Dispatchers.IO) {
        batch.withLock {
            if (!checked) {
                channels.first().indexed()
                checked = true
            }
            if (parallelDownloads) {
                val completed = BooleanArray(items.size)
                val lost = AtomicBoolean()
                workers(items.size) { worker, index ->
                    if (lost.get()) return@workers
                    try {
                        if (items.size == 1) worker.singleDownload { consume(worker, items[index]) }
                        else consume(worker, items[index])
                        completed[index] = true
                    } catch (_: LostDownload) {
                        // Let the other workers finish committing verified files.
                        lost.set(true)
                    }
                }
                if (lost.get()) {
                    ensureActive()
                    reconnect()
                    channels.first().indexed()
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

private class SftpFiles(private val channel: ChannelSftp, private val index: RemoteCatalog) : RemoteLibrary {
    val connected: Boolean get() = channel.isConnected
    // Only called while the batch mutex grants exclusive access to this idle channel.
    suspend fun singleDownload(block: suspend () -> Unit) {
        channel.bulkRequests = SINGLE_READS
        try {
            block()
        } finally {
            channel.bulkRequests = SHARED_READS
        }
    }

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

    fun indexed() = index.refresh(channel)?.records?.mapNotNull { it.book }
    override fun catalog(): List<RemoteBook> = indexed() ?: listNames().map(::readBook)

    fun compact() {
        indexed()
        index.compact(channel)
    }

    fun revise(base: CatalogRevision, book: RemoteBook?, data: InputStream?) {
        require((data == null) == (book == null))
        indexed()
        if (index.descriptor?.library != base.library) throw LibraryConflict()
        if (book != null) putObject(V2, book, checkNotNull(data)) {}
        index.publish(channel, Change(base.library, base.uuid, base.revision, book))
    }

    fun verifyCopy(book: RemoteBook) {
        if (book !in indexed().orEmpty()) throw LibraryConflict()
        val path = book.objectPath()
        if (attributes(path)?.isReg != true) throw LibraryConflict()
        channel.get(path).use { verify(it, null, book) {} }
    }

    fun deletePermanently(base: CatalogRevision) {
        val book = requireNotNull(base.book)
        val state = index.refresh(channel) ?: throw LibraryConflict()
        val row = state.records.singleOrNull { it.uuid == base.uuid } ?: throw LibraryConflict()
        if (state.library != base.library || row.revision != base.revision || row.book != book) throw LibraryConflict()
        val path = book.objectPath()
        val attrs = attributes(path)
        if (attrs != null && !attrs.isReg) throw LibraryConflict()
        // Publish first so a failed revision check can never remove live bytes.
        index.publish(channel, Change(base.library, base.uuid, base.revision, null))
        if (attrs == null) return
        val latest = index.refresh(channel) ?: throw LibraryConflict()
        if (latest.records.any { it.book?.id == book.id }) throw LibraryConflict()
        try {
            channel.rm(path)
        } catch (e: SftpException) {
            if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) return
            // A server may permit journal writes but refuse unlink. Restore visibility.
            val deleted = latest.records.single { it.uuid == base.uuid }
            if (deleted.book == null && attributes(path)?.isReg == true) {
                index.publish(channel, Change(base.library, base.uuid, deleted.revision, book))
            }
            throw e
        }
    }

    fun migrate(temp: File) {
        val books = catalog()
        require(index.legacy)
        index.initialize(channel, books) { stage ->
            for (book in books) {
                val file = File.createTempFile("migration", ".epub", temp)
                try {
                    download(book, file) {}
                    file.inputStream().use { putObject(stage, book, it) {} }
                } finally {
                    file.delete()
                }
            }
            if (catalog().toSet() != books.toSet() || !index.legacy) throw LibraryConflict()
        }
    }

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
        if (index.current == null || index.legacy) indexed()
        if (!index.legacy) {
            if (index.current == null) index.initialize(channel, emptyList())
            val library = checkNotNull(index.descriptor).library
            val existing = index.current!!.records.find { it.book?.id == book.id }
            if (existing != null && existing.book != book) throw LibraryConflict()
            putObject(V2, book, input, progress)
            if (existing == null) {
                val prior = index.current!!.records.find { it.origin == book.id }
                if (prior?.book != null) throw LibraryConflict()
                index.publish(channel, Change(library, prior?.uuid ?: index.key(library, book.id), prior?.revision, book))
            }
            return
        }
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

    private fun putObject(base: String, book: RemoteBook, input: InputStream, progress: (Long) -> Unit) {
        val dir = "$base/objects/" + book.id.take(2)
        if (!channel.directory("$base/objects")) throw LibraryConflict()
        channel.ensureDirectory(dir)
        val path = "$dir/" + book.id.drop(2)
        fun verifyRemote(file: String) {
            val info = channel.lstat(file)
            if (!info.isReg || info.size != book.size) throw LibraryConflict()
            channel.get(file).use { verify(it, null, book) {} }
        }
        if (channel.attrs(path) != null) {
            verify(input, null, book, progress)
            verifyRemote(path)
            return
        }
        val temp = "$dir/.part-" + UUID.randomUUID()
        try {
            channel.put(temp).use { verify(input, it, book, progress) }
            verifyRemote(temp)
            try { channel.rename(temp, path) } catch (e: SftpException) {
                if (channel.attrs(path) == null) throw e
                verifyRemote(path)
                channel.rm(temp)
            }
        } catch (e: Exception) {
            try { channel.rm(temp) } catch (_: SftpException) {}
            throw e
        }
    }

    override fun download(book: RemoteBook, destination: File, progress: (Long) -> Unit) {
        try {
            downloadVerified(book, destination, progress)
        } catch (e: Exception) {
            // The socket can reset before JSch updates the channel's connected flag.
            val reset = e is java.net.SocketException || e is SftpException && e.cause is java.net.SocketException
            if (e !is LibraryConflict && (e is IOException || e is SftpException) && (reset || !connected)) {
                throw LostDownload(e)
            }
            throw e
        }
    }

    private fun downloadVerified(book: RemoteBook, destination: File, progress: (Long) -> Unit) {
        if (index.current == null && !index.legacy) indexed()
        val path = if (index.current != null) {
            val dir = "$V2/objects/" + book.id.take(2)
            if (!channel.directory("$V2/objects") || !channel.directory(dir)) throw LibraryConflict()
            val file = "$dir/" + book.id.drop(2)
            val info = channel.lstat(file)
            if (!info.isReg || info.size != book.size) throw LibraryConflict()
            file
        } else {
            val dir = "$root/" + book.id
            if (!exists(root) || !exists(dir) || read(dir) != book) throw LibraryConflict()
            "$dir/content"
        }
        channel.get(path).use { input ->
            publishDownload(destination, book, progress, input) { input.close() }
        }
    }
}

internal fun publishDownload(
    destination: File, book: RemoteBook, progress: (Long) -> Unit, input: InputStream,
    finish: () -> Unit = {},
) {
    val stage = File.createTempFile("doxa-", ".part", destination.absoluteFile.parentFile)
    try {
        stage.outputStream().use { verify(input, it, book, progress) }
        finish()
        Files.move(stage.toPath(), destination.toPath(), ATOMIC_MOVE)
    } finally {
        stage.delete()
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

package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** Persist this binding outside credential backups. A grant or installation ID is never a profile. */
@Serializable
internal data class OwnerIdentity(val binding: Binding, val profileId: String) {
    init {
        require(uuidName.matches(profileId) && profileId[14] == '4' && profileId != binding.libraryId)
    }

    val directory get() = "${binding.root}/profiles/$profileId"

    fun checkStore(host: Host) {
        if (inspect(host, binding) != this)
            throw SetupFailure("The library or owner profile changed. Check the server before reconnecting.")
    }

    companion object {
        fun inspect(host: Host, endpoint: Binding): OwnerIdentity {
            val header = host.storeHeader(endpoint.root, profiles = true)
                ?: throw SetupFailure("No library found. Check the folder or create a library first.")
            if (header.keys != setOf("schema", "encoding", "layout", "libraryId", "createdAtMillis",
                    "ownerProfileId", "access") || header.long("schema") != 4L ||
                header.long("encoding") != 1L || header.text("layout") != "bundle1" ||
                header.long("createdAtMillis") < 0)
                throw SetupFailure("Unsupported library header. Select a schema 4 library.")
            if (header.text("access") != "personal")
                throw SetupFailure("Personal SFTP is disabled for this library. Contact the server owner.")
            return OwnerIdentity(endpoint.copy(libraryId = header.text("libraryId")), header.text("ownerProfileId"))
        }
    }
}

/** Single-writer, never-shared SFTP. Shared-library fallback requires a separate handoff. */
internal class OwnerLibrary private constructor(
    private val host: Host, val identity: OwnerIdentity, private val shared: SftpProvider
) : Closeable {
    companion object {
        fun connect(host: Host, endpoint: Binding, create: Boolean, expected: OwnerIdentity?): OwnerLibrary {
            require(expected == null || (!create && expected.binding == endpoint))
            host.requireHelperAbsent()
            val identity = if (create) OwnerIdentity(endpoint, UUID.randomUUID().toString())
                else OwnerIdentity.inspect(host, endpoint)
            if (expected != null && identity != expected)
                throw SetupFailure("The saved library or owner profile changed. Check the server.")
            val state = ConnectionState(identity.binding, Mode.SFTP, sftpWarningAccepted = true)
            val provider = SftpProvider(host, state, identity)
            if (create) provider.initialize()
            provider.cleanRevision()
            // Only descend after comparing both IDs with the pin. Never enumerate profiles.
            host.checkDirectory("${identity.directory}/books")
            return OwnerLibrary(host, identity, provider)
        }
    }

    private val library get() = identity.binding.libraryId

    @Synchronized override fun close() = shared.close()

    @Synchronized fun inventory() = shared.inventory()

    @Synchronized fun publish(record: EntryRecord, operation: String, cover: ByteArray?,
                              input: () -> InputStream, beforeCommit: (JsonObject) -> Unit) =
        shared.publish(record, operation, cover, input, beforeCommit = beforeCommit)

    @Synchronized fun verify(record: EntryRecord, destination: OutputStream) =
        shared.verify(record, destination)

    private fun checkScope(file: ProfileFile): Long {
        val revision = shared.cleanRevision()
        file.book?.let(shared::checkLive)
        return revision
    }

    private fun path(file: ProfileFile, create: Boolean): String? {
        val base = identity.directory
        host.checkDirectory(base)
        file.book?.let { book ->
            var part = "$base/books"
            require(host.stat(part)?.directory == true)
            for (name in listOf(book.bookHash, book.generationId)) {
                part += "/$name"
                if (host.stat(part) == null) {
                    if (!create) return null
                    host.mkdir(part)
                }
                require(host.stat(part)?.directory == true)
            }
        }
        return "$base/${file.relativePath()}"
    }

    private fun load(file: ProfileFile, path: String): ProfileValue? {
        val entry = host.stat(path) ?: return null
        require(entry.regular && entry.size in 1L..file.kind.limit.toLong())
        val bytes = host.get(path).use { it.bounded(file.kind.limit) }
        require(bytes.size.toLong() == entry.size)
        return file.decode(library, identity.profileId, bytes)
    }

    @Synchronized fun read(file: ProfileFile): ProfileValue? {
        val revision = checkScope(file)
        val result = path(file, false)?.let { load(file, it) }
        check(shared.cleanRevision() == revision)
        return result
    }

    /** A lost reply is reconciled by reading this file again. Never unlink a prior value. */
    @Synchronized fun replace(file: ProfileFile, expected: ProfileValue?, payload: JsonElement): ProfileValue {
        host.requireHelperAbsent()
        val revision = checkScope(file)
        val bytes = file.encode(library, identity.profileId, (expected?.revision ?: 0L) + 1, payload)
        val next = file.decode(library, identity.profileId, bytes)
        if (expected != null && !host.atomicReplace)
            throw SetupFailure("This SFTP server cannot atomically replace reading data. Use Cloud Librarian.")
        val dest = requireNotNull(path(file, true))
        fun checkPrior() {
            val actual = load(file, dest)
            if (actual?.revision != expected?.revision || actual?.digest != expected?.digest)
                throw SetupFailure("Reading data changed. Refresh before saving.")
        }
        checkPrior()
        val stage = dest.substringBeforeLast('/') + "/.pending-" + UUID.randomUUID()
        require(host.stat(stage) == null)
        host.put(stage, bytes.inputStream())
        require(load(file, stage) == next)
        check(checkScope(file) == revision && path(file, false) == dest)
        checkPrior()
        host.requireHelperAbsent()
        if (expected == null) host.publish(stage, dest) else host.rename(stage, dest)
        check(read(file) == next)
        return next
    }
}

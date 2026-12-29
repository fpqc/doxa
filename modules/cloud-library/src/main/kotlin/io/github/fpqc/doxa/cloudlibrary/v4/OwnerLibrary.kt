package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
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

/** Single-writer SFTP. Shared-library fallback requires a separate administrative handoff. */
internal class OwnerLibrary private constructor(
    private val host: Host, val identity: OwnerIdentity, private val shared: SftpProvider,
    private val interval: OwnerFallback? = null
) : RemoteProvider by shared, ProfileStore {
    override val access = ProfileAccess(identity, "manager", null, interval?.plan?.rootId, interval?.plan?.handoffId)
    override val profileReader = ProfileReader(this)
    override val state get() = shared.state.copy(profileKey = profileReader.accessKey, profileId = profileReader.profileId)
    override fun scanShared() = inventory()
    @Synchronized override fun recordsForCatalog(rebuild: Boolean) = shared.ownerRecords(rebuild)
    @Synchronized override fun sharedRevision() = shared.cleanRevision()

    companion object {
        fun connect(host: Host, endpoint: Binding, create: Boolean, expected: OwnerIdentity?,
                    recovery: Map<String, JsonObject> = emptyMap(), newProfile: String = UUID.randomUUID().toString()): OwnerLibrary {
            require(expected == null || (!create && expected.binding == endpoint))
            host.requireHelperAbsent()
            val identity = if (create) OwnerIdentity(endpoint, newProfile)
                else OwnerIdentity.inspect(host, endpoint)
            if (expected != null && identity != expected)
                throw SetupFailure("The saved library or owner profile changed. Check the server.")
            val state = ConnectionState(identity.binding, Mode.SFTP, sftpWarningAccepted = true)
            val provider = SftpProvider(host, state, identity)
            if (create) provider.initialize()
            if (recovery.isNotEmpty()) {
                require(expected == identity)
                for ((operation, args) in recovery) provider.resumePersonal(operation, args)
            }
            provider.cleanRevision()
            // Only descend after comparing both IDs with the pin. Never enumerate profiles.
            host.checkDirectory("${identity.directory}/books")
            return OwnerLibrary(host, identity, provider)
        }

        fun fallback(connection: Host, receipt: OwnerFallback, recovery: FallbackPublication?): OwnerLibrary {
            require(recovery == null || recovery.receipt == receipt)
            receipt.checkStore(connection)
            val host = FallbackHost(connection, receipt)
            val owner = receipt.plan.owner
            host.checkDirectory("${owner.directory}/books")
            val state = ConnectionState(owner.binding, Mode.SFTP, sftpWarningAccepted = true,
                rootId = receipt.plan.rootId)
            val provider = SftpProvider(host, state, owner, receipt)
            if (recovery != null) host.publication(recovery.operation, resume = true) {
                provider.resumeFallback(recovery)
            }
            host.checkStaging()
            provider.cleanRevision()
            return OwnerLibrary(host, owner, provider, receipt)
        }
    }

    private val library get() = identity.binding.libraryId

    @Synchronized override fun close() = shared.close()

    /** Return the revision to approve for reactivation only after closing this writer. */
    @Synchronized fun finishFallback(): Long {
        check(interval != null)
        return try {
            (host as FallbackHost).checkStaging()
            shared.cleanRevision()
        } finally { close() }
    }

    @Synchronized fun inventory() = shared.inventory()

    @Synchronized fun publish(record: EntryRecord, operation: String, cover: ByteArray?,
                              input: () -> InputStream, allowLargeSftp: Boolean = false,
                              updateCatalog: Boolean = true, beforeCommit: (JsonObject) -> Unit) =
        if (host is FallbackHost) host.publication(operation, resume = false) {
            shared.publish(record, operation, cover, input, allowLargeSftp = allowLargeSftp, beforeCommit = beforeCommit)
        } else {
            var staged = false
            val confirmed = shared.publish(record, operation, cover, input, allowLargeSftp = allowLargeSftp) {
                staged = true
                beforeCommit(it)
            }
            if (staged && updateCatalog) shared.publishRecords(confirmed)
            confirmed
        }

    @Synchronized internal fun publishRecords(snapshot: Inventory) = shared.publishRecords(snapshot)

    @Synchronized fun verify(record: EntryRecord, destination: OutputStream) =
        shared.verify(record, destination)

    private fun checkFormat(file: ProfileFile, value: ProfileValue?, format: String?) {
        if (file.kind == ProfileKind.PROGRESS && value != null)
            require(value.payload.jsonArray.all { it.jsonObject.text("format") == format })
    }

    private fun path(file: ProfileFile, create: Boolean): String? {
        if (file.kind == ProfileKind.METADATA) {
            val base = "${identity.binding.root}/sidecars"
            host.checkDirectory(base)
            return "$base/${file.relativePath()}"
        }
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

    private fun load(file: ProfileFile, path: String): StoredProfile? {
        val bytes = host.profileBytes(path, file.kind.limit) ?: return null
        return if (file.kind == ProfileKind.NOTES)
            NotesLayout.read(file, identity.profileId, bytes) { host.noteChunk(path, it) }
        else StoredProfile(file.decode(library, identity.profileId, bytes))
    }

    @Synchronized override fun read(file: ProfileFile): ProfileValue? {
        val revision = shared.cleanRevision()
        val format = file.book?.let(shared::checkLive)
        val result = path(file, false)?.let { load(file, it)?.value }
        result?.let { file.validate(library, it) }
        checkFormat(file, result, format)
        check(shared.cleanRevision() == revision)
        return result
    }

    /** A lost reply is reconciled by reading this file again. Never unlink a prior value. */
    @Synchronized override fun replace(file: ProfileFile, expected: ProfileValue?, payload: JsonElement): ProfileValue {
        host.requireHelperAbsent()
        val revision = shared.cleanRevision()
        val format = file.book?.let(shared::checkLive)
        val bytes = file.encode(library, identity.profileId, (expected?.revision ?: 0L) + 1, payload)
        val next = file.decode(library, identity.profileId, bytes)
        checkFormat(file, next, format)
        if (expected != null && !host.atomicReplace)
            throw SetupFailure("This SFTP server cannot atomically replace reading data. Use Cloud Librarian.")
        val dest = requireNotNull(path(file, true))
        val prior = load(file, dest)
        if (prior?.value != expected) throw SetupFailure("STALE")
        prior?.let { file.validate(library, it.value) }
        file.validate(library, next, expected)
        val memberships = file.newMemberships(library, expected, next)
        memberships.forEach(shared::checkLive)
        fun checkWriter() {
            check(shared.cleanRevision() == revision && file.book?.let(shared::checkLive) == format)
            check(path(file, false) == dest)
            host.requireHelperAbsent()
        }
        val layout = if (file.kind == ProfileKind.NOTES) {
            (prior?.notes ?: NotesLayout()).append(next.noteAdditions(expected)) { digest, chunk ->
                host.sealNotes(dest, digest, chunk, ::checkWriter)
            }
        } else null
        val body = layout?.head(file, identity.profileId, next.revision, next.digest) ?: bytes
        val stage = dest.substringBeforeLast('/') + "/.pending-" + UUID.randomUUID()
        require(host.stat(stage) == null)
        host.put(stage, body.inputStream())
        // Read all referenced bytes, even for previously verified chunks. Only a full match
        // with both validated histories permits the final atomic change of head.
        require(load(file, stage) == StoredProfile(next, layout ?: NotesLayout()))
        if (load(file, dest) != prior) throw SetupFailure("STALE")
        memberships.forEach(shared::checkLive)
        checkWriter()
        if (expected == null) host.publish(stage, dest) else host.rename(stage, dest)
        check(read(file) == next)
        return next
    }
}

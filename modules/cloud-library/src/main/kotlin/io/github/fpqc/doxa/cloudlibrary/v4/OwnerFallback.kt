package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.InputStream

/** Persist the approved binding before withdrawal so a lost response can be reconciled. */
@Serializable
internal data class Withdrawal(
    val owner: OwnerIdentity, val rootId: String, val revision: Long,
    val handoffId: String, val rosterDigest: String
) {
    init {
        require(rootId.matches(Regex("[0-9]+-[0-9]+")) && revision >= 0 && revision % 2 == 0L)
        require(uuidName.matches(handoffId) && handoffId[14] == '4' &&
            handoffId != owner.profileId && handoffId != owner.binding.libraryId)
        require(hashName.matches(rosterDigest))
    }

    fun args(expected: Long) = buildJsonObject {
        require(expected >= revision && expected % 2 == 0L)
        put("profileId", owner.profileId)
        put("handoffId", handoffId)
        put("rosterDigest", rosterDigest)
        put("expectedRevision", expected)
        put("confirmed", true)
        put("exclusive", true)
    }
}

/** Authority for one owner-only interval. Never infer this from a missing executable. */
@Serializable
internal data class OwnerFallback(val plan: Withdrawal, val gateId: String) {
    init { require(hashName.matches(gateId)) }

    fun checkStore(host: Host) {
        checkEvidence(host)
        host.requireHelperAbsent()
    }

    // A withdrawn gate may still exist during an explicitly approved uninstall or reinstall.
    fun checkEvidence(host: Host) {
        val root = plan.owner.binding.root
        val header = host.storeHeader(root, profiles = true, fallback = true)
            ?: throw SetupFailure("The shared library is missing. Check the server before reconnecting.")
        val allowed = setOf("schema", "encoding", "layout", "libraryId", "createdAtMillis",
            "ownerProfileId", "access", "rootId", "gateId", "authorityId", "lastHandoffId",
            "handoffId", "rosterDigest", "accessModel")
        header.requireUserModel()
        if (!allowed.containsAll(header.keys) || header["access"] != JsonPrimitive("fallback") ||
            header["schema"] != JsonPrimitive(4) || header["encoding"] != JsonPrimitive(1) ||
            header["layout"] != JsonPrimitive("bundle1") || header.long("createdAtMillis") < 0 ||
            header["rootId"] != JsonPrimitive(plan.rootId) || header["gateId"] != JsonPrimitive(gateId) ||
            header["ownerProfileId"] != JsonPrimitive(plan.owner.profileId) ||
            header["libraryId"] != JsonPrimitive(plan.owner.binding.libraryId) ||
            header["handoffId"] != JsonPrimitive(plan.handoffId) ||
            header["rosterDigest"] != JsonPrimitive(plan.rosterDigest) ||
            (("authorityId" in header) != ("lastHandoffId" in header)) ||
            ("authorityId" in header && !hashName.matches(header.text("authorityId"))) ||
            ("lastHandoffId" in header && (!uuidName.matches(header.text("lastHandoffId")) ||
                header.text("lastHandoffId")[14] != '4')) ||
            requireNotNull(host.stat("$root/revision")).size < plan.revision)
            throw SetupFailure("Owner fallback changed. Reopen Manage access to verify the handoff.")
        val path = "$root/handoffs/${plan.handoffId}.json"
        require(host.stat(path)?.regular == true)
        val receipt = decode(host.get(path).use { it.bounded(65536) })
        val evidence = receipt.getValue("evidence").jsonObject
        require(receipt.long("revision") == plan.revision &&
            listOf("schema", "libraryId", "rootId", "ownerProfileId", "gateId", "handoffId", "rosterDigest")
                .all { evidence[it] == header[it] } &&
            evidence["prior"] == (header["lastHandoffId"] ?: JsonNull) &&
            evidence["authorityId"] == (header["authorityId"] ?: header["gateId"]) &&
            hashName.matches(evidence.text("historyDigest")))
    }
}

/** Save this before commit. The same operation may resume only in the original interval. */
@Serializable
internal data class FallbackPublication(
    val receipt: OwnerFallback, val operation: String, val args: JsonObject
) {
    init {
        require(uuidName.matches(operation) && args.keys == setOf("scope"))
        val scope = args.getValue("scope").jsonObject
        require(scope.keys == setOf("action", "expectedRevision", "sha256", "generationId",
            "recordDigest", "length", "predecessorTombstoneDigest"))
        require(scope.text("action") == "publish" &&
            scope.long("expectedRevision") >= receipt.plan.revision &&
            scope.long("expectedRevision") % 2 == 0L &&
            hashName.matches(scope.text("sha256")) && hashName.matches(scope.text("recordDigest")))
        BookGeneration(receipt.plan.owner.binding.libraryId, scope.text("sha256"), scope.text("generationId"))
    }
}

/** Check each individual mutation, including private staging and rename. Plain SFTP
 * cannot exclude an unrelated full-access writer between this check and the call. */
internal class FallbackHost(private val host: Host, private val fallback: OwnerFallback) : Host by host {
    private var closed = false
    override val connected get() = !closed && host.connected

    private var publishing: String? = null

    fun checkStaging() {
        if (host.list("${fallback.plan.owner.binding.root}/staging").any { it != publishing })
            throw SetupFailure("An upload is unfinished. Reconnect with its saved operation before writing.")
    }

    fun <T> publication(operation: String, resume: Boolean, block: () -> T): T {
        check(publishing == null)
        require(uuidName.matches(operation))
        if (!resume) checkStaging()
        publishing = operation
        return try {
            checkStaging()
            block()
        } finally {
            publishing = null
        }
    }

    private fun checkWriter() {
        check(connected)
        fallback.checkStore(host)
        checkStaging()
    }

    override fun mkdir(path: String) {
        checkWriter()
        host.mkdir(path)
    }

    override fun put(path: String, body: InputStream, append: Boolean) {
        checkWriter()
        host.put(path, body, append)
    }

    override fun publish(from: String, to: String) {
        checkWriter()
        host.publish(from, to)
    }

    override fun rename(from: String, to: String) {
        checkWriter()
        host.rename(from, to)
    }

    override fun chmod(path: String, mode: Int) = error("Permission changes unavailable during fallback")
    override fun remove(path: String, directory: Boolean) = error("Removal unavailable during fallback")
    override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T =
        error("Only SFTP file operations are available during fallback")

    override fun close() {
        closed = true
        host.close()
    }
}

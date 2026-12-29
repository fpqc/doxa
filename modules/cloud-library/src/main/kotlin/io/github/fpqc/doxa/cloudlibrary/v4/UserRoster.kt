package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

internal const val USER_ACCESS_MODEL = "users-v1"
internal val libraryRoles = setOf("guest", "friend", "manager")

internal fun JsonObject.requireUserModel() {
    if (this["accessModel"] != JsonPrimitive(USER_ACCESS_MODEL))
        throw SetupFailure("This library uses an incompatible access model. Check the helper and library version with the owner.")
}

internal fun JsonObject.flag(name: String): Boolean {
    val field = getValue(name).jsonPrimitive
    require(!field.isString)
    return field.boolean
}

/** A reviewed snapshot, scoped to one endpoint. Administrative changes use the revision as a precondition. */
@Serializable
@ConsistentCopyVisibility
data class LibraryUser internal constructor(
    internal val binding: Binding, internal val rootId: String, val profileId: String, val displayName: String,
    val role: String, val status: String, val accessRevision: Long, val isOwner: Boolean, val deviceCount: Int,
) {
    val revoked get() = status == "revoked"
    init {
        validateOwnerEndpoint(binding, profileId, rootId)
        checkDeviceLabel(displayName)
        require(status in setOf("active", "pending", "revoked") && role in libraryRoles &&
            accessRevision > 0 && deviceCount >= 0 && (!isOwner || (role == "manager" && !revoked)))
    }

    internal companion object {
        fun parse(status: GateStatus, row: JsonObject): LibraryUser {
            val user = LibraryUser(status.owner.binding, status.rootId, row.text("profileId"),
                row.text("displayName"), row.text("role"), row.text("status"), row.long("accessRevision"),
                row.flag("isOwner"), row.long("deviceCount").also { require(it in 0L..Int.MAX_VALUE.toLong()) }.toInt())
            require(user.isOwner == (user.profileId == status.owner.profileId))
            return user
        }
    }
}

internal data class RosterEntry(
    val owner: OwnerIdentity, val rootId: String, val grantId: String, val fingerprint: String,
    val revoked: Boolean, val role: String = "manager", val isOwner: Boolean = true, val accessRevision: Long = 1,
    val label: String = "Owner device", val enrolledAtMillis: Long = 0, val issuer: String = "admin",
) {
    init {
        ProfileAccess(owner, role, grantId, rootId, accessRevision = accessRevision, isOwner = isOwner)
        require(sshFingerprint.matches(fingerprint))
        checkDeviceLabel(label)
        require(enrolledAtMillis >= 0 && (issuer == "admin" || (uuidName.matches(issuer) && issuer[14] == '4')))
    }

    fun matches(grant: GateGrant) = !revoked && owner == grant.owner && rootId == grant.rootId &&
        grantId == grant.grantId && fingerprint == grant.fingerprint && isOwner == grant.access.isOwner

    companion object {
        fun parse(binding: Binding, rootId: String, row: JsonObject): RosterEntry =
            RosterEntry(OwnerIdentity(binding, row.text("profileId")), rootId, row.text("grantId"),
                row.text("fingerprint"), row.flag("revoked"), row.text("role"), row.flag("isOwner"),
                row.long("accessRevision"), row.text("label"), row.long("enrolledAtMillis"), row.text("issuer"))
    }
}

internal class RosterPages(val entries: JsonArray, val digest: String)

/** A page cursor is valid only within the original digest and increasing UUID order. */
internal fun accessPages(id: String, fetch: (JsonObject) -> JsonObject): RosterPages {
    val entries = mutableListOf<JsonElement>()
    var token: String? = null
    var cursor: String? = null
    do {
        val page = fetch(buildJsonObject {
            cursor?.let {
                put("cursor", it)
                put("rosterDigest", requireNotNull(token))
            }
        })
        page.requireUserModel()
        val digest = page.text("rosterDigest")
        require(hashName.matches(digest))
        if (token != null && token != digest) throw SetupFailure("Access changed. Refresh the device list.")
        token = digest
        val rows = page.getValue("entries").jsonArray
        require(rows.size <= 64)
        for (entry in rows) {
            val uuid = entry.jsonObject.text(id)
            require(uuidName.matches(uuid) && uuid[14] == '4' && uuid > (entries.lastOrNull()?.jsonObject?.text(id) ?: ""))
            entries.add(entry)
        }
        cursor = if (page["cursor"] == JsonNull) null else page.text("cursor")
        require(cursor == null || rows.isNotEmpty() && cursor == entries.last().jsonObject.text(id))
    } while (cursor != null)
    return RosterPages(JsonArray(entries), requireNotNull(token))
}

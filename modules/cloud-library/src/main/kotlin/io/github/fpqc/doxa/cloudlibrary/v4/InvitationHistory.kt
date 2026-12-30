package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*

/** Historical permission at issue time. Only a fresh roster can establish access now. */
data class InvitationSummary internal constructor(
    val invitationId: String, val profileId: String, val displayName: String?, val role: String,
    val createdAtMillis: Long, val expiresAtMillis: Long, val state: String, val grantId: String?,
) {
    val open get() = state in setOf("issued", "pending", "approved")
}

internal fun invitationHistory(
    reply: JsonObject, library: String, root: String, issuer: String, profile: String,
): List<InvitationSummary> {
    require(reply.text("libraryId") == library && reply.text("rootId") == root && reply.text("issuerId") == issuer)
    val entries = reply.getValue("entries").jsonArray
    require(entries.size <= 50)
    val ids = mutableSetOf<String>()
    return entries.map { item ->
        val row = item.jsonObject
        val id = row.text("invitationId").also(::requireV4)
        require(ids.add(id))
        val recipient = row.text("profileId").also(::requireV4)
        val admin = issuer == "admin"
        require((recipient != profile) == admin)
        val name = if (admin) row.text("displayName").also(::checkDeviceLabel) else null
        val role = row.text("role")
        require(role in libraryRoles && (admin || role != "guest"))
        val state = row.text("state")
        require(state in setOf("issued", "pending", "approved", "confirmed", "expired", "cancelled", "disputed"))
        val grant = if (state == "confirmed") row.text("grantId").also(::requireV4) else null
        val created = row.long("createdAtMillis")
        val expires = row.long("expiresAtMillis")
        require(created > 0 && expires > created)
        InvitationSummary(id, recipient, name, role, created, expires, state, grant)
    }
}

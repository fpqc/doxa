package io.github.fpqc.doxa

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.*
import java.util.UUID
import io.github.fpqc.doxa.cloudlibrary.SshRoutes
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json

/** Each saved server owns its queues, approvals, account keys and cached catalog.
 * The original server keeps the original preference filenames. */
internal class CloudServerContext(base: Context, val id: String) : ContextWrapper(base) {
    override fun getSharedPreferences(name: String, mode: Int) =
        super.getSharedPreferences(if (id.isNotEmpty() && name in stores) "${name}_$id" else name, mode)

    companion object {
        private val stores = setOf("cloud_library_v4", "cloud_owner_v4", "primary_v4", "cloud_routes")
    }
}

internal class CloudServers(private val app: Context, private val scope: CoroutineScope,
    private val factory: (Context, CoroutineScope) -> LibrarySftp) {
    private val index = app.getSharedPreferences("cloud_server_list", Context.MODE_PRIVATE)
    private var session = SupervisorJob(scope.coroutineContext[Job])
    val selected get() = index.getString("active", "").orEmpty()
    val ids get() = setOf("") + index.getStringSet("servers", emptySet()).orEmpty()
    private fun context(id: String): Context = if (id.isEmpty()) app else CloudServerContext(app, id)
    private fun open() = factory(context(selected), CoroutineScope(scope.coroutineContext + session))
        .also { it.servers = this }
    var current by mutableStateOf(open())
        private set

    fun name(id: String) = index.getString("name:$id", null)
        ?: runCatching { owner(id)?.binding?.host }.getOrNull() ?: cloudText(R.string.cl_initial_server)

    private fun owner(id: String): CloudKey? =
        context(id).getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
            .getString("sshAdminV1", null)?.let { Json.decodeFromString<CloudKey>(it) }

    fun otherOwners() = ids.filter { it != selected }.mapNotNull { id ->
        runCatching { owner(id) }.getOrNull()?.takeIf { it.full && it.requestedBy == null && it.generatedHere }
    }.distinctBy { it.fingerprint }

    fun select(id: String?, name: String = "") {
        val old = current
        check(!old.busy && !old.connected && !old.client.working && old.remote.provider == null &&
            !old.enrollment.busy && !old.readers.busy && old.remote.proposal == null)
        val next = id ?: UUID.randomUUID().toString()
        val edit = index.edit()
        if (id == null) {
            require(name.isNotBlank() && name.length <= 80)
            edit.putStringSet("servers", ids + next).putString("name:$next", name)
        } else require(id in ids)
        old.cancelRequest()
        check(edit.putString("active", next).commit())
        session.cancel()
        SshRoutes.clear()
        old.catalog.value = SftpCatalog()
        session = SupervisorJob(scope.coroutineContext[Job])
        current = open().also { it.accessPanel = true
            if (id == null) it.setup = true }
    }
}

internal fun Context.keyUsedElsewhere(key: CloudKey): Boolean {
    val active = (this as? CloudServerContext)?.id.orEmpty()
    val index = getSharedPreferences("cloud_server_list", Context.MODE_PRIVATE)
    return (setOf("") + index.getStringSet("servers", emptySet()).orEmpty()).any { id ->
        if (id == active) false else {
            val saved = CloudServerContext(applicationContext, id)
                .getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE).getString("sshAdminV1", null)
            saved != null && Json.decodeFromString<CloudKey>(saved).alias == key.alias
        }
    }
}

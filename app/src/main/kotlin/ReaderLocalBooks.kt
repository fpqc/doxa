package io.github.fpqc.doxa

import android.content.SharedPreferences
import io.github.fpqc.doxa.cloudlibrary.v3.EntryRecord
import io.github.fpqc.doxa.cloudlibrary.v3.Inventory
import io.github.fpqc.doxa.data.RecentFileItem
import kotlinx.coroutines.CancellationException

/**
 * Permission changes fence the old writer, not the book on this phone. Resolve the
 * previous Room binding once, against the live generation. Commit the resulting
 * bindings and the revision marker together with the new catalog, after its final check.
 */
internal suspend fun PrimaryLibrary.restoreReaderBooks(
    data: Inventory,
    edit: SharedPreferences.Editor,
    hash: suspend (RecentFileItem) -> Pair<String, Long>,
): List<EntryRecord> {
    val state = manager.state ?: return emptyList()
    val revision = state.accessRevision ?: return emptyList()
    if (state.readerRole == null || state.grantId == null) return emptyList()
    val current = requireNotNull(state.profileKey)
    val marker = "localBooks/${data.library}/${state.profileId}/${state.grantId}"
    val last = prefs.getLong(marker, 0)
    // Older builds skipped detached entries. Revisit those once without granting
    // a second chance to bind available files on an already checked revision.
    if (last > revision || (last == revision && prefs.getBoolean("$marker/detached", false))) return emptyList()
    val reader = requireNotNull(remote.profileReader)
    check(remote.state == state && reader.accessKey == current && reader.profileId == state.profileId)
    val previous = reader.previousBookKeys(last.takeIf { it > 0 && it < revision })
    edit.putLong(marker, revision).putBoolean("$marker/detached", true)
    if (previous.isEmpty()) return emptyList()

    // Default download IDs need no preference. Read IDs once instead of querying
    // Room for every combination of old access revision, role and remote book.
    val localIds = store.getAllBookIdsForMaintenance()
    if (localIds.isEmpty()) return emptyList()
    val restored = mutableListOf<EntryRecord>()
    val pending = manager.queue.snapshot().mapTo(hashSetOf()) { it.bookHash }
    for ((digest, record) in data.books) {
        val path = "$digest/${record.scope.generationId}"
        if (record.damage != null || digest in pending || digest in data.problems ||
            prefs.contains(pref("id/$path")) || prefs.contains(pref("verified/$path"))) continue
        // Prefer the previously verified binding. A missing verification marker
        // may identify a detached placeholder, never a readable local copy.
        val verified = previous.keys.firstOrNull { prefs.contains("${data.library}/$it/verified/$path") }
        val old = verified ?: previous.keys.firstOrNull { prior ->
            val priorId = prefs.getString("${data.library}/$prior/id/$path", null)
                ?: "cloud-$prior-$digest-${record.scope.generationId}"
            priorId in localIds
        } ?: continue
        val source = "${data.library}/$old"
        val download = "cloud-$old-$digest-${record.scope.generationId}"
        val id = prefs.getString("$source/id/$path", null) ?: download
        // A separately downloaded copy keeps its own history. Never collapse two Room rows.
        if (store.getFileByBookId(localId(record)) != null) continue
        val row = store.getFileByBookId(id) ?: continue
        if (row.isDeleted || row.sourceFolderUri != null || row.isOpdsStream() || row.type.name != record.format) continue
        if (row.isAvailable) {
            if (verified == null || last == revision) continue
            val matches = try {
                hash(row) == (digest to record.length)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                false
            }
            if (!matches) continue
            edit.putLong(pref("verified/$path"), System.currentTimeMillis())
                .remove("$source/verified/$path")
            restored.add(record)
        } else {
            // Remove download clears the URI. A missing original still has its URI.
            if (row.uriString != null || row.fileSize != record.length) continue
        }
        edit.putString(pref("id/$path"), id)
        // Only personal readers who already owned this row may resume reading sync.
        // Never carry a Guest's activity, an old outbox or a pending edit into a new role.
        val owner = "reader-owner/$id"
        if (state.readerRole != "guest" && previous[old] != "guest" &&
            (id == download || prefs.getString(owner, null) == "profiles/$old/${data.library}/$path/")) {
            edit.putString(owner, "profiles/$current/${data.library}/$path/")
        }
    }
    return restored
}

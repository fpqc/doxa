package io.github.fpqc.doxa.cloudlibrary.v3

import kotlinx.serialization.json.*

private val order = compareBy<LibraryEvent>({ it.updated }, { it.device }, { it.id }, { it.digest })

data class NoteHeads internal constructor(val versions: List<LibraryEvent>) {
    val conflict get() = versions.size > 1
    fun combined() = versions.mapNotNull { it.noteText }.joinToString("\n\n")
    fun keep(id: String) = versions.single { it.id == id }.noteText
}

data class ProjectedItem(val origin: LibraryEvent, val fields: JsonObject, val deleted: Boolean,
                         val notes: NoteHeads?)

data class BookProjection(
    val items: Map<String, ProjectedItem>,
    val notes: Map<String, NoteHeads>,
    val metadata: JsonObject,
    val hidden: Boolean?,
    val provenance: JsonObject?,
    val pending: Set<String>,
    val quarantined: Set<String>,
)

/** Facts, including losing edits, are the merge state. A projection is never a merge operand. */
class EventHistory(val scope: BookGeneration, events: Collection<LibraryEvent> = emptyList()) {
    val facts = events.toSet()
    init { require(facts.all { it.scope == scope }) }

    fun merge(peer: EventHistory): EventHistory {
        require(scope == peer.scope)
        return EventHistory(scope, facts + peer.facts)
    }

    fun project(validRecordFields: JsonObject = JsonObject(emptyMap())): BookProjection {
        val bad = sortedSetOf<String>()
        val pending = sortedSetOf<String>()
        val ids = facts.groupBy { it.id }
        for (duplicates in ids.values) if (duplicates.size > 1) duplicates.forEach { bad.add(it.item) }
        val items = sortedMapOf<String, ProjectedItem>()
        val notes = sortedMapOf<String, NoteHeads>()
        for ((item, group) in facts.groupBy { it.item }.toSortedMap()) {
            val versions = group.filter { it.kind == "note" }
            val updates = group.filter { it.kind in itemKinds }
            val creates = updates.filter { it.action == "create" }
            val kinds = group.map { it.kind }.toSet() - "note"
            if (group.any { it.created != group.first().created } || kinds.size > 1 ||
                creates.size > 1 || versions.isNotEmpty() && kinds.any { it !in itemKinds } ||
                versions.map { it.payload["parentId"] to it.payload["replyId"] }.distinct().size > 1)
                bad.add(item)
            if (item in bad) continue
            val heads = mutableSetOf<LibraryEvent>()
            val remaining = mutableMapOf<String, Int>()
            val children = mutableMapOf<String, MutableList<LibraryEvent>>()
            for (version in versions) {
                remaining[version.id] = version.supersedes.size
                for (parent in version.supersedes) {
                    val candidates = ids[parent]
                    if (candidates != null && (candidates.size != 1 ||
                            candidates.single().kind != "note" || candidates.single().item != item)) bad.add(item)
                    children.getOrPut(parent) { mutableListOf() }.add(version)
                }
            }
            // Topological traversal. Missing parents block descendants, never consume visible heads.
            val ready = ArrayDeque(versions.filter { it.supersedes.isEmpty() })
            val seen = mutableSetOf<String>()
            while (ready.isNotEmpty()) {
                val v = ready.removeFirst()
                seen.add(v.id)
                heads.add(v)
                for (parent in v.supersedes) heads.remove(ids.getValue(parent).single())
                for (child in children[v.id].orEmpty()) {
                    val n = remaining.getValue(child.id) - 1
                    remaining[child.id] = n
                    if (n == 0) ready.add(child)
                }
            }
            if (seen.size < versions.size) {
                // Strip missing edges separately to distinguish cycles from incomplete delivery.
                val blocked = versions.filterNot { it.id in seen }
                val degree = blocked.associate { v -> v.id to v.supersedes.count { it in remaining && it !in seen } }.toMutableMap()
                val roots = ArrayDeque(degree.filterValues { it == 0 }.keys)
                while (roots.isNotEmpty()) {
                    val key = roots.removeFirst()
                    degree.remove(key)
                    for (child in children[key].orEmpty()) {
                        val n = (degree[child.id] ?: continue) - 1
                        degree[child.id] = n
                        if (n == 0) roots.add(child.id)
                    }
                }
                if (degree.isNotEmpty()) bad.add(item)
                else pending.addAll(blocked.map { it.id })
            }
            if (item in bad) continue
            val visible = if (heads.isEmpty()) null else NoteHeads(heads.sortedWith(order))
            if (visible != null) notes[item] = visible
            if (updates.isEmpty()) continue
            val origin = creates.singleOrNull()
            if (origin == null) {
                pending.addAll(updates.map { it.id })
                continue
            }
            val fields = sortedMapOf<String, JsonElement>()
            val edits = updates.filter { it.action != "delete" }.sortedWith(order)
            edits.forEach { fields.putAll(requireNotNull(it.fields)) }
            val delete = updates.filter { it.action == "delete" }.maxOfOrNull { it.updated }
            val last = maxOf(edits.last().updated, versions.filter { it.id in seen }.maxOfOrNull { it.updated } ?: 0L)
            items[item] = ProjectedItem(origin, JsonObject(fields), delete != null && delete >= last, visible)
        }
        val valid = facts.filterNot { it.item in bad }.sortedWith(order)
        val metadata = sortedMapOf<String, JsonElement>()
        for (e in valid) if (e.kind == "metadata" && e.payload.text("origin") == "reextracted")
            metadata.putAll(requireNotNull(e.fields))
        metadata.putAll(validRecordFields)
        for (e in valid) if (e.kind == "metadata" && e.payload.text("origin") == "user")
            metadata.putAll(requireNotNull(e.fields))
        return BookProjection(items, notes, JsonObject(metadata),
            valid.lastOrNull { it.kind == "visibility" }?.payload?.get("hidden")?.jsonPrimitive?.boolean,
            valid.lastOrNull { it.kind == "provenance" }?.payload, pending, bad)
    }
}

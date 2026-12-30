package io.github.fpqc.doxa.cloudlibrary.v3

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Review all effects against one clean inventory before asking for consent. Each
 * successful delete consumes exactly two revisions. Bind that sequence up front.
 * Never rebase an approval after another writer advances the library.
 */
fun RemoteProvider.prepareRemovals(
    books: List<Pair<EntryRecord, String>>,
    device: String,
    now: Long,
): List<Removal> {
    require(books.isNotEmpty())
    require(books.distinctBy { it.first.scope.bookHash }.size == books.size)
    require(books.distinctBy { it.second }.size == books.size)
    val base = cleanRevision()
    require(base <= Long.MAX_VALUE - 2L * books.size)
    return books.mapIndexed { i, (book, localId) ->
        val plan = prepareRemoval(book, device, localId, now)
        check(plan.scope.long("expectedRevision") == base)
        if (i == 0) plan else Removal(JsonObject(
            plan.scope + ("expectedRevision" to JsonPrimitive(base + 2L * i))
        ))
    }
}

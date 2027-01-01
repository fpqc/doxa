package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.AppAction
import io.github.fpqc.doxa.shared.ReaderTabKind
import io.github.fpqc.doxa.shared.canOpenMobileTab
import io.github.fpqc.doxa.shared.reconcileAvailableBooks
import io.github.fpqc.doxa.shared.reduce

/** Reconcile both groups once per operation. Never keep the library across a reader load. */
internal class TabAdmission(
    val tabs: AppTabState,
    val requested: RecentFileItem?,
) {
    /** Null means the requested group cannot accept the book. */
    fun open(kind: ReaderTabKind, id: String): AppTabState? {
        if (!tabs.isEnabled) return tabs
        if (!canOpenMobileTab(tabs.group(kind).openBookIds, id)) return null
        return tabs.reduce(AppAction.BookTabOpened(kind, id))
    }

    fun close(kind: ReaderTabKind, id: String): AppTabState =
        tabs.reduce(AppAction.BookTabClosed(kind, id))
}

internal fun AppTabState.forTabAction(
    books: List<RecentFileItem>,
    requestedId: String? = null,
): TabAdmission {
    if (!isEnabled) return TabAdmission(this, null)
    // Only IDs already in a group are queried by reconcileAvailableBooks.
    // Keep its trim/blank semantics. Do not cap before checking availability:
    // persisted groups can contain stale IDs ahead of the valid ones.
    val pending = HashSet<String>()
    for (kind in ReaderTabKind.entries) {
        for (id in group(kind).openBookIds) {
            val key = id.trim()
            if (key.isNotEmpty()) pending.add(key)
        }
    }
    val found = HashSet<String>()
    var requested: RecentFileItem? = null
    if (pending.isNotEmpty() || requestedId != null) {
        for (book in books) {
            if (book.bookId == requestedId && requested == null) requested = book
            if (pending.remove(book.bookId)) found.add(book.bookId)
            if (pending.isEmpty() && (requestedId == null || requested != null)) break
        }
    }
    return TabAdmission(reconcileAvailableBooks(found), requested)
}

internal fun AppTabState.closeGroups(kinds: Set<ReaderTabKind>): AppTabState =
    kinds.fold(this) { tabs, kind -> tabs.reduce(AppAction.BookTabsClosed(kind)) }

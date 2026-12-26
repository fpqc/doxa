package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.shared.AnnotationIdentity
import io.github.fpqc.doxa.shared.AnnotationIds
import io.github.fpqc.doxa.shared.afterEdit
import io.github.fpqc.doxa.paginatedreader.data.LayoutSources
import io.github.fpqc.doxa.shared.ReaderLocator

/** A snapshot of either the entire book or just the records shown by one layout.
 * Only a difference between two snapshots of the SAME layout is an edit. */
internal data class AnnotationRecords(
    val highlights: List<UserHighlight> = emptyList(),
    val bookmarks: Set<Bookmark> = emptySet(),
) {
    suspend fun project(layout: LayoutSources?): AnnotationRecords {
        suspend fun display(locator: ReaderLocator, index: Int, cfi: String) =
            if (!locator.sourceAddress) locator else layout?.source(index)?.showAnnotation(locator, cfi)
        return AnnotationRecords(
            highlights.mapNotNull { h ->
                display(h.locator, h.chapterIndex, h.cfi)?.let { h.copy(locator = it) }
            },
            bookmarks.mapNotNullTo(linkedSetOf()) { b ->
                display(b.locator, b.chapterIndex, b.cfi)?.let { b.copy(locator = it) }
            },
        )
    }

    /** Keep the authored extent on style and note changes, even if the middle
     * of a multi-block selection is currently hidden. */
    suspend fun edited(before: AnnotationRecords, after: AnnotationRecords, layout: LayoutSources?): AnnotationRecords {
        suspend fun capture(locator: ReaderLocator, index: Int, bookmark: Boolean): ReaderLocator {
            if (layout == null || locator.sourceAddress) return locator
            return layout.source(index)?.storeAnnotation(locator, bookmark) ?: locator
        }
        val oldMarks = before.highlights.associateBy { it.id }
        val edits = after.highlights.associateBy { it.id }
        val marks = highlights.mapNotNull { stored ->
            val old = oldMarks[stored.id] ?: return@mapNotNull stored
            val changed = edits[stored.id] ?: return@mapNotNull null
            if (old == changed) stored else if (stored.locator.sourceAddress || (old.locator == changed.locator && old.text == changed.text))
                changed.copy(identity = stored.identity?.afterEdit(), locator = stored.locator)
            else changed.copy(identity = stored.identity?.afterEdit(), locator = capture(changed.locator, changed.chapterIndex, false))
        }.toMutableList()
        for (new in after.highlights) if (new.id !in oldMarks && highlights.none { it.id == new.id }) {
            marks += new.copy(locator = capture(new.locator, new.chapterIndex, false))
        }
        val oldKeys = before.bookmarks.mapTo(hashSetOf()) { it.locationKey }
        val current = after.bookmarks.associateBy { it.locationKey }
        val pins = bookmarks.mapNotNullTo(linkedSetOf()) { stored ->
            if (stored.locationKey !in oldKeys) stored
            else current[stored.locationKey]?.let {
                if (it.label == stored.label) stored
                else stored.copy(label = it.label, identity = stored.identity?.afterEdit(stored.createdAtMillis))
            }
        }
        for (new in after.bookmarks) if (new.locationKey !in oldKeys && bookmarks.none { it.locationKey == new.locationKey }) {
            pins += new.copy(locator = capture(new.locator, new.chapterIndex, true))
        }
        return AnnotationRecords(marks, pins)
    }
}

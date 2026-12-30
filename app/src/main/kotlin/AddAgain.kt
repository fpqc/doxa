package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.Pending
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.hasReadingPositionForSync

internal data class AddAgain(
    val source: TransferRequestScope,
    val upload: Pending,
    val title: String,
    val head: String,
)

// Only a pristine import can back a new generation without bringing prior history along.
internal fun RecentFileItem.canBindFreshGeneration(): Boolean =
    isAvailable && !isDeleted && !hasReadingPositionForSync() && readingPositionModifiedTimestamp == 0L &&
        tags.isEmpty() && bookmarksJson.emptyHistory() && highlightsJson.emptyHistory()

private fun String?.emptyHistory() = isNullOrBlank() || trim() == "[]"

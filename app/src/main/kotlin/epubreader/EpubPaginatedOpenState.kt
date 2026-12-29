package io.github.fpqc.doxa.epubreader

internal const val TAG_EPUB_PAGINATED_OPEN_DIAG = "EpubPaginatedOpenDiag"

internal enum class PageWait { RESTORING, COUNTING, NONE }

// Block turns until the anchor is readable. Remaining page counts only gate the slider.
internal fun canTurnPaginatedPage(initialized: Boolean, restoring: Boolean) = initialized && !restoring

internal fun pageWait(initialized: Boolean, restoring: Boolean, counting: Boolean) = when {
    !canTurnPaginatedPage(initialized, restoring) -> PageWait.RESTORING
    counting -> PageWait.COUNTING
    else -> PageWait.NONE
}

/** The restoring surface already owns the centered status until reading is possible. */
internal fun PageWait.showFooter() = this != PageWait.RESTORING

internal fun shouldSavePaginatedOpenPosition(
    isPaginatedMode: Boolean,
    hasPaginator: Boolean,
    isPagerInitialized: Boolean,
    isReconfigurationRestoring: Boolean,
    pageCount: Int,
    pageToSave: Int
): Boolean = io.github.fpqc.doxa.shared.reader.shouldSaveSharedPaginatedOpenPosition(
    isPaginatedMode = isPaginatedMode,
    hasPaginator = hasPaginator,
    isPagerInitialized = isPagerInitialized,
    isReconfigurationRestoring = isReconfigurationRestoring,
    pageCount = pageCount,
    pageToSave = pageToSave,
)

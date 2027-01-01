package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy

// The first page enables a control. Refining a positive estimate does not change readiness.
internal fun hasPages(count: () -> Int) = derivedStateOf(structuralEqualityPolicy()) { count() > 0 }

internal const val TAG_EPUB_PAGINATED_OPEN_DIAG = "EpubPaginatedOpenDiag"

internal enum class PageWait { RESTORING, COUNTING, NONE }

// Block turns until the anchor is readable. Counting can continue without a footer or seeking.
internal fun canTurnPaginatedPage(initialized: Boolean, restoring: Boolean) = initialized && !restoring

internal fun pageWait(initialized: Boolean, restoring: Boolean, counting: Boolean) = when {
    !canTurnPaginatedPage(initialized, restoring) -> PageWait.RESTORING
    counting -> PageWait.COUNTING
    else -> PageWait.NONE
}

// A drained queue can also mean a file failed. Never display provisional page counts.
internal fun PageWait.showFooter(finalCounts: Boolean) = this == PageWait.NONE && finalCounts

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

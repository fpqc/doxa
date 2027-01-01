package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.paginatedreader.EpubPageSpread
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.reader.ReaderJumpHistory

/** A return belongs to one visit. Dismissing it does not discard Back/Forward history. */
internal class EpubReturnVisit {
    private val images = mutableMapOf<ReaderLocator, EpubOverviewReturn>()
    private var active by mutableStateOf<ReaderJumpHistory?>(null)

    fun landed(history: ReaderJumpHistory, origin: ReaderLocator?, preview: EpubOverviewReturn?) {
        images.keys.retainAll(history.locators.toSet())
        if (origin != null && origin in history.locators && preview != null) images[origin] = preview
        active = history
    }

    fun marker(history: ReaderJumpHistory, pageCount: Int): ReaderLocator? =
        if (active == history) history.sliderReturn(false, pageCount) else null

    fun markerState(history: ReaderJumpHistory, count: () -> Int) = derivedStateOf(structuralEqualityPolicy()) {
        marker(history, count())
    }

    fun preview(target: ReaderLocator): EpubOverviewReturn? = images[target]

    fun dismiss() { active = null }
}

// The slider uses zero-based book pages. Keep the full locator for precise vertical returns.
internal fun ReaderJumpHistory.sliderReturn(preferOverview: Boolean, pageCount: Int): ReaderLocator? {
    if (preferOverview) return null
    fun ReaderLocator.inRange() = pageIndex?.let { it in 0 until pageCount } == true
    return backLocator?.takeIf { it.inRange() } ?: forwardLocator?.takeIf { it.inRange() }
}

/**
 * Returns the page that represents the reader position at the moment an explicit jump starts.
 *
 * A settled page is authoritative after a pager scroll has completed. While a pager scroll is
 * still in progress, currentPage is the page currently presented by the pager and is the best
 * available snapshot for an explicit navigation event.
 */
internal fun authoritativePaginatedPageIndex(
    currentPageIndex: Int,
    settledPageIndex: Int,
    isScrollInProgress: Boolean
): Int? {
    return if (isScrollInProgress) {
        currentPageIndex.takeIf { it >= 0 } ?: settledPageIndex.takeIf { it >= 0 }
    } else {
        settledPageIndex.takeIf { it >= 0 } ?: currentPageIndex.takeIf { it >= 0 }
    }
}

/** A single jump's view of the current paginator. Never cache it across reflow. */
internal class EpubJumpPages(
    private val pageCount: Int,
    private val locatorForPage: (Int) -> Locator?,
    private val chapterForPage: (Int) -> Int?,
) {
    fun origin(
        currentPageIndex: Int,
        settledPageIndex: Int,
        isScrollInProgress: Boolean,
        fallbackLocator: Locator?,
    ): ReaderLocator? {
        val page = authoritativePaginatedPageIndex(currentPageIndex, settledPageIndex, isScrollInProgress)
            ?: return null
        locatorForPage(page)?.let { return it.toEpubJumpLocator(page) }
        val fallback = fallbackLocator ?: return null
        val chapter = chapterForPage(page)
        if (chapter != null && chapter != fallback.chapterIndex) return null
        return fallback.toEpubJumpLocator(page)
    }

    fun target(
        pageIndex: Int,
        targetLocator: Locator? = null,
        fallbackChapterIndex: Int? = null,
        allowPageFallback: Boolean = false,
    ): ReaderLocator? {
        if (pageIndex < 0) return null
        val page = if (pageCount > 0) pageIndex.coerceAtMost(pageCount - 1) else pageIndex
        return resolve(page, targetLocator, fallbackChapterIndex, allowPageFallback)
    }

    fun spreadStep(step: Int, twoPage: Boolean): ReaderLocator? {
        if (step < 1) return null
        val page = EpubPageSpread.spreadToBookPage(step - 1, pageCount, twoPage)
        return target(page, allowPageFallback = true)
    }

    // Native vertical has its own page count even while book pagination is incomplete.
    fun nativeStep(step: Int): ReaderLocator? =
        if (step < 1) null else resolve(step - 1, null, null, allowPageFallback = true)

    private fun resolve(
        page: Int,
        explicit: Locator?,
        chapter: Int?,
        allowPageFallback: Boolean,
    ): ReaderLocator? {
        val locator = explicit ?: locatorForPage(page)
        if (locator != null) return locator.toEpubJumpLocator(page)
        if (!allowPageFallback) return null
        return ReaderLocator(
            chapterIndex = chapter ?: chapterForPage(page),
            pageIndex = page,
            cfi = "android-page:$page"
        )
    }
}

internal fun androidLocatorCfiToLocator(cfi: String): Locator? {
    val parts = cfi.takeIf { it.startsWith("android-locator:") }?.split(':') ?: return null
    return Locator(
        chapterIndex = parts.getOrNull(1)?.toIntOrNull() ?: return null,
        blockIndex = parts.getOrNull(2)?.toIntOrNull() ?: return null,
        charOffset = parts.getOrNull(3)?.toIntOrNull() ?: return null
    )
}

internal fun ReaderLocator.toAndroidLocatorOrNull(): Locator? {
    val chapter = chapterIndex
    val block = blockIndex
    val offset = charOffset
    if (chapter != null && block != null && offset != null) return Locator(chapter, block, offset)
    return cfi?.let(::androidLocatorCfiToLocator)
}

internal fun Locator.toEpubJumpLocator(
    pageIndex: Int? = null,
    cfiOverride: String? = null
): ReaderLocator {
    return ReaderLocator(
        chapterIndex = chapterIndex,
        pageIndex = pageIndex,
        blockIndex = blockIndex,
        charOffset = charOffset,
        cfi = cfiOverride ?: "android-locator:$chapterIndex:$blockIndex:$charOffset"
    )
}

// Library deep links carry stored block offsets alongside a possibly coarse
// publication CFI. History expects a live native point tagged as an Android locator.
internal suspend fun ReaderLocator.librarySearchOrigin(
    restore: suspend (Locator) -> Locator,
): ReaderLocator {
    val stored = toAndroidLocatorOrNull() ?: return this
    if (stored.chapterIndex < 0 || stored.blockIndex < 0 || stored.charOffset < 0) return this
    return restore(stored).toEpubJumpLocator(pageIndex)
}

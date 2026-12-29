package io.github.fpqc.doxa.paginatedreader

internal fun resolvePaginatedReconfigurationAnchor(
    currentPageLocator: Locator?,
    fallbackLocator: Locator?
): Locator? = io.github.fpqc.doxa.shared.reader.resolveSharedPaginatedReconfigurationAnchor(
    currentPageAnchor = currentPageLocator,
    fallbackAnchor = fallbackLocator,
)

/** The first few slots may need a new origin to reach earlier pages while counting. */
internal fun canRenumberSpreads(
    dragging: Boolean, scrolling: Boolean, offset: Float, counting: Boolean, spread: Int,
): Boolean = !dragging && !scrolling && offset == 0f && (!counting || spread < 4)

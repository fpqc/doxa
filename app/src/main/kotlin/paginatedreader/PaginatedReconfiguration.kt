package io.github.fpqc.doxa.paginatedreader

internal fun resolvePaginatedReconfigurationAnchor(
    currentPageLocator: Locator?,
    fallbackLocator: Locator?
): Locator? = io.github.fpqc.doxa.shared.reader.resolveSharedPaginatedReconfigurationAnchor(
    currentPageAnchor = currentPageLocator,
    fallbackAnchor = fallbackLocator,
)

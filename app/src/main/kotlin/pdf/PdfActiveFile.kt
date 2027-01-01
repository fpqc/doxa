package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.data.RecentFileItem

// A stable book ID outranks every URI match. Keep the original list precedence within each pass.
internal fun pdfActiveFile(
    allRecentFiles: List<RecentFileItem>,
    rawLibraryFiles: List<RecentFileItem>,
    recentFiles: List<RecentFileItem>,
    selectedBookIdForPane: String?,
    uri: String,
): RecentFileItem? =
    selectedBookIdForPane?.let { selectedId ->
        allRecentFiles.find { it.bookId == selectedId }
            ?: rawLibraryFiles.find { it.bookId == selectedId }
            ?: recentFiles.find { it.bookId == selectedId }
    } ?: allRecentFiles.find { it.uriString == uri }
        ?: rawLibraryFiles.find { it.uriString == uri }
        ?: recentFiles.find { it.uriString == uri }

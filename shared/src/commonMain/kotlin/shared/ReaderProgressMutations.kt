package io.github.fpqc.doxa.shared

import io.github.fpqc.doxa.shared.pdf.PdfSpreadLayout
import io.github.fpqc.doxa.shared.reader.ReaderSettings

fun pdfReadingProgressPercentage(
    pageIndex: Int,
    totalPages: Int,
    displayMode: PdfDisplayMode = PdfDisplayMode.PAGINATION,
    spreadSettings: ReaderSettings = ReaderSettings(),
): Float {
    if (totalPages <= 0) return 0f
    if (displayMode == PdfDisplayMode.PAGINATION) {
        return PdfSpreadLayout.progressPercent(pageIndex, totalPages, spreadSettings)
    }
    return (pageIndex.coerceIn(0, totalPages - 1) + 1).toFloat() / totalPages * 100f
}

fun BookItem.withPdfReadingProgress(
    pageIndex: Int,
    progressPercentage: Float,
    modifiedAt: Long = currentTimestamp(),
): BookItem {
    val normalizedProgress = progressPercentage.coerceIn(0f, 100f)
    if (lastPageIndex == pageIndex && this.progressPercentage == normalizedProgress) {
        return this
    }
    return copy(
        lastPageIndex = pageIndex,
        progressPercentage = normalizedProgress,
        readingPositionModifiedTimestamp = modifiedAt,
    )
}

fun BookItem.withReaderSessionState(
    session: BookItem,
    modifiedAt: Long = currentTimestamp(),
): BookItem {
    val readingStateIsUnchanged =
        progressPercentage == session.progressPercentage &&
            lastPageIndex == session.lastPageIndex &&
            readerPosition == session.readerPosition &&
            readerSettings == session.readerSettings &&
            readerFormatIsLocal == session.readerFormatIsLocal &&
            readerLocalFormatSettings == session.readerLocalFormatSettings &&
            readerThemeIsLocal == session.readerThemeIsLocal &&
            readerLocalThemeSettings == session.readerLocalThemeSettings &&
            pdfThemeIsLocal == session.pdfThemeIsLocal &&
            pdfLocalThemeSettings == session.pdfLocalThemeSettings &&
            readerAutoScrollIsLocal == session.readerAutoScrollIsLocal &&
            readerAutoScrollLocalSpeed == session.readerAutoScrollLocalSpeed &&
            readerAutoScrollLocalMinSpeed == session.readerAutoScrollLocalMinSpeed &&
            readerAutoScrollLocalMaxSpeed == session.readerAutoScrollLocalMaxSpeed &&
            pdfAutoScrollIsLocal == session.pdfAutoScrollIsLocal &&
            pdfAutoScrollLocalSpeed == session.pdfAutoScrollLocalSpeed &&
            pdfAutoScrollLocalMinSpeed == session.pdfAutoScrollLocalMinSpeed &&
            pdfAutoScrollLocalMaxSpeed == session.pdfAutoScrollLocalMaxSpeed &&
            readerBookmarks == session.readerBookmarks &&
            readerHighlights == session.readerHighlights
    if (readingStateIsUnchanged) return this
    return copy(
        progressPercentage = session.progressPercentage,
        lastPageIndex = session.lastPageIndex,
        readerPosition = session.readerPosition,
        readerSettings = session.readerSettings,
        readerFormatIsLocal = session.readerFormatIsLocal,
        readerLocalFormatSettings = session.readerLocalFormatSettings,
        readerThemeIsLocal = session.readerThemeIsLocal,
        readerLocalThemeSettings = session.readerLocalThemeSettings,
        pdfThemeIsLocal = session.pdfThemeIsLocal,
        pdfLocalThemeSettings = session.pdfLocalThemeSettings,
        readerAutoScrollIsLocal = session.readerAutoScrollIsLocal,
        readerAutoScrollLocalSpeed = session.readerAutoScrollLocalSpeed,
        readerAutoScrollLocalMinSpeed = session.readerAutoScrollLocalMinSpeed,
        readerAutoScrollLocalMaxSpeed = session.readerAutoScrollLocalMaxSpeed,
        pdfAutoScrollIsLocal = session.pdfAutoScrollIsLocal,
        pdfAutoScrollLocalSpeed = session.pdfAutoScrollLocalSpeed,
        pdfAutoScrollLocalMinSpeed = session.pdfAutoScrollLocalMinSpeed,
        pdfAutoScrollLocalMaxSpeed = session.pdfAutoScrollLocalMaxSpeed,
        readerBookmarks = session.readerBookmarks,
        readerHighlights = session.readerHighlights,
        readingPositionModifiedTimestamp = modifiedAt,
    )
}

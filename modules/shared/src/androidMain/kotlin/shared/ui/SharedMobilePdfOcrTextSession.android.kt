package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.BookItem
import io.github.fpqc.doxa.shared.pdf.PdfTextPageSession

/**
 * Android does not use the shared OCR on-demand path: PdfPageComposable owns
 * selection OCR through ML Kit with its own ripple indicator, so the shared
 * overlay fallback stays inert here.
 */
internal actual suspend fun openSharedMobilePdfOcrTextSession(
    book: BookItem,
    pageIndex: Int,
    password: String?,
): PdfTextPageSession? = null

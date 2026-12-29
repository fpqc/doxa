package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.BookItem
import io.github.fpqc.doxa.shared.PdfTocEntry

internal expect suspend fun loadSharedMobilePdfOutline(
    book: BookItem,
    password: String? = null,
): List<PdfTocEntry>

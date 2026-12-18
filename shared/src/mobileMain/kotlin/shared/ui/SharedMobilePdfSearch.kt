package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.BookItem
import io.github.fpqc.doxa.shared.pdf.SharedPdfSearchResult

internal expect suspend fun searchSharedMobilePdf(
    book: BookItem,
    query: String,
    password: String? = null,
): List<SharedPdfSearchResult>

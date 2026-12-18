package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.BookItem
import io.github.fpqc.doxa.shared.pdf.IosPdfOcrLanguagePreferences
import io.github.fpqc.doxa.shared.pdf.IosPdfOcrTextPageSession
import io.github.fpqc.doxa.shared.pdf.PdfTextPageSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal actual suspend fun openSharedMobilePdfOcrTextSession(
    book: BookItem,
    pageIndex: Int,
    password: String?,
): PdfTextPageSession? = withContext(Dispatchers.Default) {
    IosPdfOcrTextPageSession.open(
        path = book.path,
        pageIndex = pageIndex,
        password = password,
        languages = IosPdfOcrLanguagePreferences.languages,
    )
}

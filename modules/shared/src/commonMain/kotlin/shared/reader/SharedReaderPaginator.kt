package io.github.fpqc.doxa.shared.reader

/** Page estimates for the shared reader engine. */
interface SharedReaderPaginator {
    suspend fun paginate(
        book: SharedEpubBook,
        settings: ReaderSettings,
        viewport: ReaderViewportSpec,
        readCache: Boolean = true
    ): List<ReaderPage>
}

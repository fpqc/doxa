package io.github.fpqc.doxa.paginatedreader

internal fun resolveStableChapterStartPage(
    chapterIndex: Int,
    chapterCount: Int,
    chapterStartPage: (Int) -> Int?,
): Int? = io.github.fpqc.doxa.shared.reader.resolveSharedStableChapterStartPage(
    chapterIndex = chapterIndex,
    chapterCount = chapterCount,
    chapterStartPage = chapterStartPage,
)

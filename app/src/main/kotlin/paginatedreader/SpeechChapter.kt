package io.github.fpqc.doxa.paginatedreader

// Block CFIs are chapter-relative. Unscoped media overlays retain their own matching rules.
internal fun speechMatchesChapter(speechChapter: Int?, pageChapter: Int?): Boolean =
    speechChapter == null || speechChapter == pageChapter

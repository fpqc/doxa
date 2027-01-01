package io.github.fpqc.doxa.tts

internal fun buildTtsNotificationContextLabel(
    chapterTitle: String?,
    chapterIndex: Int?,
    totalChapters: Int?,
    bookProgressPercent: Int?,
): String {
    return buildString {
        if (chapterIndex != null && totalChapters != null) {
            append("Chapter ${chapterIndex + 1} of $totalChapters")
            if (!chapterTitle.isNullOrBlank()) append(": $chapterTitle")
        } else if (!chapterTitle.isNullOrBlank()) {
            append(chapterTitle)
        }
        if (bookProgressPercent != null) {
            if (isNotEmpty()) append(" - ")
            append("$bookProgressPercent%")
        }
    }.ifBlank { "TTS" }
}

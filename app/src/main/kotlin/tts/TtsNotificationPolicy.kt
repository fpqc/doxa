package io.github.fpqc.doxa.tts

internal fun shouldUseSeparateTtsMediaButtonPreferences(): Boolean {
    // Media3 1.8.0 can crash its legacy bridge when a separate one-button custom media layout is published.
    return false
}

internal fun shouldPublishTtsTransportButtonsInCustomLayout(): Boolean {
    // Keep the legacy bridge away from indexing custom transport actions against Media3 media button preferences.
    return false
}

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

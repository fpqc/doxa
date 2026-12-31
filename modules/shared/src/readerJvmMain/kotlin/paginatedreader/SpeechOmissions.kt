package io.github.fpqc.doxa.paginatedreader

private val marker = Regex("""[0-9]{1,4}|\[[0-9]{1,4}]|\*{1,3}|[†‡]""")
private val technical = Regex("""(?:\b(?:km|cm|mm|m|ft|mi)\.|(?:\d|[=+×/−^])\s*[a-zA-Z]*|\b(?:m|km|cm|mm|ft|mi|in|kg|mg|g|s|ms|nm|pm|ha|Hz|kHz|mol|mc))$""")
private val prose = Regex("[a-zA-Z]{3,}$")

// Fitted on publisher and preprint markup. See docs/reference/speech-filter.md.
// An isolated number after a word is ambiguous. A link or punctuation matters.
private fun SemanticTextBlock.omit(span: SemanticSpan): Boolean {
    if (span.start !in text.indices || span.end !in span.start + 1..text.length ||
        span.end - span.start > 8) return false
    val value = text.substring(span.start, span.end).trim()
    if (!marker.matches(value)) return false
    if (span.noteReference || span.linkHref != null || spans.any {
            (it.noteReference || it.linkHref != null) &&
                it.start < span.end && span.start < it.end
        }) return true
    val left = text.substring(maxOf(0, span.start - 30), span.start).trimEnd()
    val right = text.substring(span.end, minOf(text.length, span.end + 18)).trimStart()
    if (technical.containsMatchIn(left) || right.firstOrNull()?.let { it in "=+×/−^" } == true) return false
    return left.lastOrNull()?.let { it in ".,;:!?…”’\"。！？" } == true ||
        (!value.first().isDigit() && prose.containsMatchIn(left))
}

internal fun SemanticTextBlock.collectSpeechOmissions(base: Int, result: MutableList<Int>) {
    for (span in spans) {
        if ((span.noteReference || span.tag == "sup" || span.style.verticalAlign == "super") && omit(span)) {
            result.add(base + span.start)
            result.add(base + span.end)
        }
    }
}

// Blank out only in the speech projection. Preserve every UTF-16 coordinate
// used by engine callbacks, selection starts, cross-page resumes and highlighting.
fun String.maskSpeechNotes(ranges: List<Int>): String {
    if (ranges.isEmpty()) return this
    val copy = toCharArray()
    for (i in ranges.indices step 2) copy.fill(' ', ranges[i], ranges[i + 1])
    return copy.concatToString()
}

fun SemanticTextBlock.speechText(): String =
    text.maskSpeechNotes(buildList { this@speechText.collectSpeechOmissions(0, this) })

package io.github.fpqc.doxa.shared.pdf

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange

/**
 * Core keystroke maintenance: takes the raw field change and returns fully
 * normalized text + paragraph attributes, Samsung-Notes rules:
 * - typing at a list paragraph start lands AFTER the marker;
 * - Enter splits: new paragraphs inherit alignment + list (an empty
 *   marker-only source exits the list instead);
 * - backspace over a marker exits the list (marker remnant removed);
 * - backspace merging paragraphs drops the merged paragraphs' lists and
 *   removes their orphaned markers at known offsets (never content-sniffed);
 * - numbered runs renumber.
 *
 * @param contentOffset chars before user content (1 when a leading ZWSP is
 *   present, 0 otherwise). The ZWSP itself is never touched.
 * @param firstStartsAtParagraphStart false when paragraph 0 is a page-split
 *   continuation (its marker lives on the previous page: don't manage one).
 * @param inheritList false for programmatic trailing-newline padding (tap
 *   below text), which stays out of lists.
 */
fun applyRichParagraphKeystroke(
    old: AnnotatedString,
    newText: String,
    newSelection: TextRange,
    contentOffset: Int = 0,
    firstStartsAtParagraphStart: Boolean = true,
    inheritList: Boolean = true,
    markerFallbackStyle: SpanStyle = SpanStyle(),
): NormalizedRichParagraphEdit {
    val selection = TextRange(
        newSelection.start.coerceIn(0, newText.length),
        newSelection.end.coerceIn(0, newText.length),
    )
    val paragraphs = readRichParagraphs(old, contentOffset)
    if (newText == old.text) {
        return NormalizedRichParagraphEdit(
            text = newText,
            selection = selection,
            effectiveShift = RichTextShift(0, 0, 0),
            shifts = emptyList(),
            markerSpans = emptyList(),
            paragraphs = paragraphs,
            typedStart = -1,
            typedEnd = -1,
        )
    }
    return RichParagraphEdit(old, paragraphs, contentOffset, markerFallbackStyle, newText, selection)
        .normalize(firstStartsAtParagraphStart, inheritList)
}

private fun locateChange(oldText: String, newText: String, cursor: Int): RichTextShift {
    val diff = newText.length - oldText.length
    // Prefer the caret when repeated characters make the change ambiguous.
    val shorter = minOf(oldText.length, newText.length)
    val at = (cursor - diff.coerceAtLeast(0)).coerceIn(0, shorter)
    val tail = at - diff.coerceAtMost(0)
    if (oldText.regionMatches(0, newText, 0, at) &&
        oldText.regionMatches(tail, newText, tail + diff, oldText.length - tail)
    ) {
        return RichTextShift(at, tail, diff)
    }
    // IME replacements can change both sides of the caret.
    var start = 0
    while (start < shorter && oldText[start] == newText[start]) start++
    var end = oldText.length
    while (end > start && end + diff > start && oldText[end - 1] == newText[end + diff - 1]) end--
    return RichTextShift(start, end, diff)
}

/** One field edit. Only marker edits change offsets after the typing range is established. */
private class RichParagraphEdit(
    private val old: AnnotatedString,
    paragraphs: List<SharedPdfRichParagraph>,
    private val contentOffset: Int,
    private val markerFallbackStyle: SpanStyle,
    private val newText: String,
    private var selection: TextRange,
) {
    private val bounds = richParagraphBounds(old.text)
    private val attrs = paragraphs.toMutableList()
    private val text = StringBuilder(newText)
    private val shifts = mutableListOf<RichTextShift>()
    private val markerSpans = mutableListOf<RichMarkerSpan>()

    fun normalize(firstStartsAtParagraphStart: Boolean, inheritList: Boolean): NormalizedRichParagraphEdit {
        val raw = locateChange(old.text, newText, selection.end)
        val index = bounds.indexOfLast { it.start <= raw.changeStart }
        val change = relocateInsertion(index, raw)
        val (start, oldEnd, diff) = change
        val newEnd = oldEnd + diff
        val added = text.substring(start, newEnd).count { it == '\n' }
        val removed = old.text.substring(start, oldEnd).count { it == '\n' }
        when {
            added > removed -> split(index, added - removed, inheritList || newEnd < text.length)
            removed > added -> {
                merge(index, removed - added, change)
                exitIfMarkerTouched(index, change)
            }
            diff < 0 -> exitIfMarkerTouched(index, change)
        }
        normalizeMarkers(firstStartsAtParagraphStart)
        // The caller applies follow-up shifts to the typed range alongside old spans.
        // Tracking it here too would stretch a typed newline across its new marker.
        return NormalizedRichParagraphEdit(
            text = text.toString(),
            selection = selection,
            effectiveShift = change,
            shifts = shifts,
            markerSpans = markerSpans,
            paragraphs = attrs,
            typedStart = if (diff > 0) start else -1,
            typedEnd = if (diff > 0) start + diff else -1,
        )
    }

    private fun oldStart(index: Int): Int = bounds[index].start + if (index == 0) contentOffset else 0

    private fun relocateInsertion(index: Int, change: RichTextShift): RichTextShift {
        val (start, end, diff) = change
        if (diff <= 0 || start != end || start != oldStart(index) || text[start] == '\n' ||
            attrs[index].listType == SharedPdfRichListType.NONE
        ) return change
        val length = richMarkerLengthAt(old.text, start)
        if (length == 0) return change
        val inserted = text.substring(start, start + diff)
        val after = start + length
        text.deleteRange(start, start + diff)
        text.insert(after, inserted)
        fun move(offset: Int) = if (offset in start..start + diff) offset + length else offset
        selection = TextRange(move(selection.start), move(selection.end))
        return RichTextShift(after, after, diff)
    }

    private fun split(index: Int, count: Int, inheritList: Boolean) {
        val source = attrs[index]
        val start = oldStart(index)
        val exit = source.listType != SharedPdfRichListType.NONE &&
            start + richMarkerLengthAt(old.text, start) == bounds[index].end
        val plain = source.copy(listType = SharedPdfRichListType.NONE)
        attrs.addAll(index + 1, List(count) { if (exit || !inheritList) plain else source })
        if (exit) {
            attrs[index] = plain
            removeMarker(start)
        }
    }

    private fun merge(index: Int, count: Int, change: RichTextShift) {
        // Work backwards. A dropped paragraph can only have a complete marker
        // left if its start is at or after the end of the removed range.
        for (removed in index + count downTo index + 1) {
            if (attrs.removeAt(removed).listType == SharedPdfRichListType.NONE) continue
            val start = oldStart(removed)
            val markerEnd = start + richMarkerLengthAt(old.text, start)
            val firstKept = maxOf(start, change.changeEndOld)
            if (firstKept < markerEnd) {
                replaceMarker(firstKept + change.diff, markerEnd - firstKept, "")
            }
        }
    }

    private fun exitIfMarkerTouched(index: Int, change: RichTextShift) {
        if (attrs[index].listType == SharedPdfRichListType.NONE) return
        val start = oldStart(index)
        val length = richMarkerLengthAt(old.text, start)
        if (length > 0 && start < change.changeEndOld && start + length > change.changeStart) {
            attrs[index] = attrs[index].copy(listType = SharedPdfRichListType.NONE)
            // Remove only surviving pieces of the OLD marker. The prose
            // following it may itself begin with digits and a period.
            val suffix = start + length - change.changeEndOld
            if (suffix > 0) replaceMarker(change.changeEndOld + change.diff, suffix, "")
            val prefix = change.changeStart - start
            if (prefix > 0) replaceMarker(start, prefix, "")
        }
    }

    private fun removeMarker(start: Int) {
        val length = richMarkerLengthAt(text, start)
        if (length > 0) replaceMarker(start, length, "")
    }

    private fun normalizeMarkers(firstStartsAtParagraphStart: Boolean) {
        // Marker edits never add line breaks. The current length delta moves
        // every remaining start by exactly the width of all previous edits.
        val initialLength = text.length
        var number = 0
        richParagraphBounds(text.toString()).forEachIndexed { index, bound ->
            if (index == 0 && !firstStartsAtParagraphStart) return@forEachIndexed
            val type = attrs[index].listType
            number = if (type == SharedPdfRichListType.NUMBERED) number + 1 else 0
            val marker = sharedPdfRichMarkerForList(type, number) ?: return@forEachIndexed
            val start = bound.start + (text.length - initialLength) + if (index == 0) contentOffset else 0
            val length = richMarkerLengthAt(text, start)
            if (length > 0 && (type == SharedPdfRichListType.BULLET || text.startsWith(marker, start))) {
                return@forEachIndexed
            }
            replaceMarker(start, length, marker)
            markerSpans += RichMarkerSpan(start, start + marker.length, markerStyle(index))
        }
    }

    private fun markerStyle(index: Int): SpanStyle {
        if (old.isEmpty()) return markerFallbackStyle
        val probe = oldStart(index.coerceAtMost(bounds.lastIndex)).coerceIn(0, old.lastIndex)
        return old.spanStyles.firstOrNull { it.start <= probe && probe < it.end }?.item ?: markerFallbackStyle
    }

    private fun replaceMarker(start: Int, length: Int, replacement: String) {
        val end = start + length
        val diff = replacement.length - length
        if (length > 0) text.deleteRange(start, end)
        if (replacement.isNotEmpty()) text.insert(start, replacement)
        shifts += RichTextShift(start, end, diff)
        fun move(point: Int) = mapRichPointThroughShift(point, start, end, diff).coerceIn(0, text.length)
        selection = TextRange(move(selection.start), move(selection.end))
        // Marker spans are created only during the final forward pass.
        // All later edits follow those spans, so only the selection moves.
    }
}

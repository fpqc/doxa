package io.github.fpqc.doxa.shared.reader

private const val LONG_COMPOUND_MIN_LENGTH = 18
private const val CJK_CHUNK_MIN_LENGTH = 4
private const val MAX_CJK_CHUNK_LENGTH = 3

private val SENTENCE_TERMINATORS = setOf('.', '!', '?', '…', '。', '！', '？')
private val CLOSING_WRAPPERS = setOf('"', '\'', '”', '’', ')', ']', '}', '»', '」', '』', '》')
private val OPENING_WRAPPERS = setOf('"', '\'', '“', '‘', '(', '[', '{', '«', '「', '『', '《')
private val CJK_OPENING_PUNCTUATION = setOf('「', '『', '《', '（', '【', '〈', '‘', '“', '(', '[', '{')
private val CJK_TRAILING_PUNCTUATION = setOf(
    '。', '！', '？', '、', '，', '；', '：', '…', '」', '』', '》', '）', '】', '〉',
    '’', '”', '.', '!', '?', ',', ';', ':', ')', ']', '}', '"', '\'',
)
private val COMMON_ABBREVIATIONS = setOf(
    "mr.",
    "mrs.",
    "ms.",
    "dr.",
    "prof.",
    "sr.",
    "jr.",
    "st.",
    "vs.",
    "etc.",
    "e.g.",
    "i.e.",
)

private data class TokenSpan(val start: Int, val end: Int)

fun computeOrpIndex(word: String): Int {
    if (word.isEmpty()) return 0
    val codePointStarts = IntArray(word.length)
    var codePointCount = 0
    var coreStartCp = -1
    var coreEndCp = -1
    var i = 0
    while (i < word.length) {
        val cpIndex = codePointCount++
        codePointStarts[cpIndex] = i
        val ch = word[i]
        val isSurrogatePair = ch.isHighSurrogate() && i + 1 < word.length && word[i + 1].isLowSurrogate()
        if (ch.isLetterOrDigit() || isSurrogatePair) {
            if (coreStartCp == -1) coreStartCp = cpIndex
            coreEndCp = cpIndex
        }
        i += if (isSurrogatePair) 2 else 1
    }
    if (codePointCount == 0) return 0
    if (coreStartCp == -1) {
        val midCp = ((codePointCount - 1) / 2).coerceIn(0, codePointCount - 1)
        return codePointStarts[midCp]
    }
    val coreLength = coreEndCp - coreStartCp + 1
    val coreOrp = when {
        coreLength <= 1 -> 0
        coreLength <= 4 -> 1
        coreLength <= 7 -> 2
        coreLength <= 10 -> 3
        coreLength <= 13 -> 4
        else -> minOf(5, (coreLength - 1) / 3)
    }
    val targetCp = (coreStartCp + coreOrp).coerceIn(0, codePointCount - 1)
    return codePointStarts[targetCp]
}

fun tokenizeBlocks(
    spineIndex: Int,
    blocks: List<RsvpSourceBlock>,
    authoredOffsetResolver: ((blockIndex: Int, charOffset: Int) -> Int?)? = null,
): List<RsvpWord> {
    val result = ArrayList<RsvpWord>()
    for (block in blocks) {
        val spans = tokenizeBlockText(block.text)
        if (spans.isEmpty()) continue
        var previousEndedSentence = false
        spans.forEachIndexed { spanIndex, span ->
            val text = block.text.substring(span.start, span.end)
            val charOffset = block.originOffset + span.start
            val charEnd = block.originOffset + span.end
            val authoredOffset = authoredOffsetResolver?.invoke(block.blockIndex, charOffset)
                ?: block.authoredOffset?.plus(span.start)
            val sentenceEnd = isSentenceEndToken(text)
            result += RsvpWord(
                text = text,
                orpIndex = computeOrpIndex(text),
                spineIndex = spineIndex,
                blockIndex = block.blockIndex,
                charOffset = charOffset,
                charEnd = charEnd,
                authoredOffset = authoredOffset,
                isSentenceStart = spanIndex == 0 || previousEndedSentence,
                isSentenceEnd = sentenceEnd,
                isParagraphEnd = spanIndex == spans.lastIndex,
            )
            previousEndedSentence = sentenceEnd
        }
    }
    return result
}

fun findStartWordIndex(
    words: List<RsvpWord>,
    targetBlockIndex: Int,
    targetCharOffset: Int,
    targetAuthoredOffset: Int? = null,
): Int {
    if (words.isEmpty()) return 0
    if (targetAuthoredOffset != null) {
        val hasAuthoredOffsets = words.any { it.authoredOffset != null }
        if (hasAuthoredOffsets) {
            val firstAtOrAfter = words.indexOfFirst { word ->
                val authoredOffset = word.authoredOffset
                authoredOffset != null && authoredOffset >= targetAuthoredOffset
            }
            if (firstAtOrAfter < 0) return words.lastIndex
            if (firstAtOrAfter > 0) {
                val previous = words[firstAtOrAfter - 1]
                val previousStart = previous.authoredOffset
                if (previousStart != null &&
                    previousStart <= targetAuthoredOffset &&
                    targetAuthoredOffset < previousStart + previous.text.length
                ) {
                    return firstAtOrAfter - 1
                }
            }
            return firstAtOrAfter.coerceIn(words.indices)
        }
    }
    val match = words.indexOfFirst { word ->
        word.blockIndex > targetBlockIndex ||
            (word.blockIndex == targetBlockIndex && word.charEnd > targetCharOffset)
    }
    return (if (match < 0) words.lastIndex else match).coerceIn(words.indices)
}

fun previousSentenceStart(words: List<RsvpWord>, currentIndex: Int): Int {
    if (words.isEmpty()) return -1
    val index = currentIndex.coerceIn(0, words.lastIndex)
    var currentStart = 0
    for (i in index downTo 0) {
        if (words[i].isSentenceStart) {
            currentStart = i
            break
        }
    }
    if (index - currentStart > 1) return currentStart
    if (currentStart <= 0) return -1
    for (i in (currentStart - 1) downTo 0) {
        if (words[i].isSentenceStart) return i
    }
    return -1
}

fun nextSentenceStart(words: List<RsvpWord>, currentIndex: Int): Int {
    if (words.isEmpty()) return 0
    val index = currentIndex.coerceIn(0, words.lastIndex)
    for (i in (index + 1) until words.size) {
        if (words[i].isSentenceStart) return i
    }
    return words.size
}

private fun tokenizeBlockText(text: String): List<TokenSpan> {
    val spans = ArrayList<TokenSpan>()
    var index = 0
    while (index < text.length) {
        while (index < text.length && text[index].isWhitespace()) index++
        if (index >= text.length) break
        val rawStart = index
        while (index < text.length && !text[index].isWhitespace()) index++
        val rawEnd = index
        for (dashSpan in splitOnDashes(text, rawStart, rawEnd)) {
            for (compoundSpan in splitLongCompound(text, dashSpan)) {
                spans += splitCjkRuns(text, compoundSpan)
            }
        }
    }
    return spans
}

private fun splitOnDashes(text: String, start: Int, end: Int): List<TokenSpan> {
    val spans = ArrayList<TokenSpan>()
    var segmentStart = start
    for (i in start until end) {
        val ch = text[i]
        if ((ch == '\u2014' || ch == '\u2013') && i + 1 < end) {
            spans += TokenSpan(segmentStart, i + 1)
            segmentStart = i + 1
        }
    }
    if (segmentStart < end) spans += TokenSpan(segmentStart, end)
    return spans
}

private fun splitLongCompound(text: String, span: TokenSpan): List<TokenSpan> {
    if (span.end - span.start < LONG_COMPOUND_MIN_LENGTH) return listOf(span)
    var hasInnerHyphen = false
    for (i in (span.start + 1) until (span.end - 1)) {
        if (text[i] == '-') {
            hasInnerHyphen = true
            break
        }
    }
    if (!hasInnerHyphen) return listOf(span)
    val pieces = ArrayList<TokenSpan>()
    var pieceStart = span.start
    for (i in span.start until span.end) {
        if (text[i] == '-' && i > pieceStart && i + 1 < span.end) {
            pieces += TokenSpan(pieceStart, i + 1)
            pieceStart = i + 1
        }
    }
    if (pieceStart < span.end) pieces += TokenSpan(pieceStart, span.end)
    return pieces
}

private fun splitCjkRuns(text: String, span: TokenSpan): List<TokenSpan> {
    var hasCjk = false
    for (i in span.start until span.end) {
        if (isCjk(text[i])) {
            hasCjk = true
            break
        }
    }
    if (!hasCjk) return listOf(span)
    val pieces = ArrayList<TokenSpan>()
    var cursor = span.start
    var i = span.start
    while (i < span.end) {
        if (!isCjk(text[i])) {
            i++
            continue
        }
        val runStart = i
        while (i < span.end && isCjk(text[i])) i++
        val attachPrefix = runStart > cursor && (cursor until runStart).all { text[it] in CJK_OPENING_PUNCTUATION }
        if (runStart > cursor && !attachPrefix) pieces += TokenSpan(cursor, runStart)
        val firstPieceIdx = pieces.size
        appendCjkChunks(runStart, i, pieces)
        if (attachPrefix && firstPieceIdx < pieces.size) {
            pieces[firstPieceIdx] = pieces[firstPieceIdx].copy(start = cursor)
        }
        while (i < span.end && text[i] in CJK_TRAILING_PUNCTUATION) i++
        if (pieces.isNotEmpty() && i > pieces.last().end) {
            pieces[pieces.lastIndex] = pieces[pieces.lastIndex].copy(end = i)
        }
        cursor = i
    }
    if (cursor < span.end) pieces += TokenSpan(cursor, span.end)
    return pieces
}

private fun appendCjkChunks(start: Int, end: Int, out: MutableList<TokenSpan>) {
    if (end - start < CJK_CHUNK_MIN_LENGTH) {
        out += TokenSpan(start, end)
        return
    }
    var cursor = start
    while (cursor < end) {
        val remaining = end - cursor
        val size = when {
            remaining > MAX_CJK_CHUNK_LENGTH && remaining == 4 -> 2
            remaining > MAX_CJK_CHUNK_LENGTH -> MAX_CJK_CHUNK_LENGTH
            else -> remaining
        }
        out += TokenSpan(cursor, cursor + size)
        cursor += size
    }
}

private fun isCjk(ch: Char): Boolean {
    val code = ch.code
    return code in 0x3040..0x30FF || // Hiragana and Katakana
        code in 0x31F0..0x31FF ||
        code in 0x3400..0x4DBF || // Han extension A
        code in 0x4E00..0x9FFF || // Han unified
        code in 0xF900..0xFAFF || // Han compatibility
        code in 0xAC00..0xD7AF || // Hangul syllables
        code in 0x1100..0x11FF || // Hangul Jamo
        code in 0x3130..0x318F || // Hangul compatibility Jamo
        code in 0xA960..0xA97F ||
        code in 0xD7B0..0xD7FF ||
        code in 0xFF66..0xFF9D // Halfwidth Katakana
}

private fun isSentenceEndToken(raw: String): Boolean {
    val stripped = trimTrailingWrappers(raw)
    if (stripped.isEmpty()) return false
    val last = stripped.last()
    if (last !in SENTENCE_TERMINATORS) return false
    if (last != '.') return true
    val core = trimLeadingWrappers(stripped).lowercase()
    if (core in COMMON_ABBREVIATIONS) return false
    if (core.length == 2 && core[0].isLetter() && core[1] == '.') return false
    return true
}

private fun trimTrailingWrappers(token: String): String {
    var end = token.length
    while (end > 0 && token[end - 1] in CLOSING_WRAPPERS) end--
    return token.substring(0, end)
}

private fun trimLeadingWrappers(token: String): String {
    var start = 0
    while (start < token.length && token[start] in OPENING_WRAPPERS) start++
    return token.substring(start)
}

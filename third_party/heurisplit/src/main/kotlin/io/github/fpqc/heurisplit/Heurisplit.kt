package io.github.fpqc.heurisplit

import java.text.BreakIterator
import java.util.Locale

/** English-style punctuation is opt-in per language. Unknown languages keep platform boundaries. */
internal class Rules(
    titles: String = "",
    references: String = "",
    continuations: String = "",
    attributes: String = "",
    ordinals: String = "",
    bareSpeech: String = "",
    endings: String = "",
    links: String = "",
    numbered: String = "",
    val flags: Int = 0,
    val marks: String = ""
) {
    val initials = flags and 1 != 0
    val uncased = flags and 2 != 0
    private val endingsByLast = words(endings).groupBy { it.last() }
    private val finalChars = endingsByLast.keys.joinToString("")

    fun matchesEnding(text: String, end: Int): Boolean {
        val last = text[end-1]
        if (last !in finalChars) return false
        val options = endingsByLast[last] ?: return false
        for (i in options.indices) {
            val ending = options[i]
            if (text.startsWith(ending, end-ending.length)) return true
        }
        return false
    }
    val links = words(links)
    val numbered = words(numbered)
    val ordinals = words(ordinals)
    val bareSpeech = words(bareSpeech)
    val titles = words(titles)
    val references = words(references)
    val continuations = words(continuations)
    val attributes = words(attributes)

    private fun words(values: String) = values.split(' ').filter(String::isNotEmpty).toSet()
}

/** One per language. Instances are immutable and safe to share between workers. */
class Heurisplit(languageTag: String) {
    private val language = Locale.forLanguageTag(languageTag)
    private val rules = packs[language.language]
    val locale: Locale = if (rules == null || rules.flags and 256 != 0) language else
        Locale.Builder().setLocale(language).setUnicodeLocaleKeyword("ss", "standard").build()

    val needsSuggestions = rules != null && rules.flags and (60 or 512 or 1024 or 2048 or 4096 or 8192) != 0

    /** Start offsets in the unmodified string, in UTF-16 code units. One paragraph per call. */
    fun starts(text: String): IntArray = starts(text, BreakIterator.getSentenceInstance(locale))

    /** Reuse an iterator created for [locale] across paragraphs on a single worker. */
    fun starts(text: String, iterator: BreakIterator): IntArray {
        iterator.setText(text)
        val result = ArrayList<Int>()
        var start = iterator.first()
        while (start != BreakIterator.DONE && start < text.length) {
            var first = start
            while (first < text.length && text[first].isWhitespace()) first++
            if (first < text.length && (result.isEmpty() || keep(text, first))) result.add(first)
            start = iterator.next()
        }
        if (needsSuggestions) {
            val original = result.size
            var space = text.indexOf(' ')
            while (space >= 0) {
                if (suggest(text, space+1)) result.add(space+1)
                space = text.indexOf(' ', space+1)
            }
            if (original != result.size) return finish(text, result.distinct().sorted().toIntArray())
        }
        return finish(text, result.toIntArray())
    }

    private fun finish(text: String, offsets: IntArray): IntArray {
        val count = compact(text, offsets)
        return if (count == offsets.size) offsets else offsets.copyOf(count)
    }

    /**
     * Compact sorted, unique UTF-16 starts (including the first) in place.
     * Return the retained count. Leading marks stay with the first spoken span.
     * Later marks stay with the preceding span. Never cross a hard line break.
     */
    @JvmOverloads
    fun compact(text: String, starts: IntArray, count: Int = starts.size): Int {
        val marks = rules?.marks ?: return count
        if (count < 2 || marks.isEmpty()) return count
        var write = 0
        var fresh = true
        var spoken = false
        for (i in 0 until count) {
            val start = starts[i]
            val end = if (i+1 < count) starts[i+1] else text.length
            var pos = start
            while (pos < end && text[pos] in marks) pos++
            val content = pos < end
            if (fresh || (spoken && content)) starts[write++] = start
            spoken = spoken || content
            var tail = end
            while (tail > start && text[tail-1] in " \t\u00a0\u202f") tail--
            fresh = tail > start && text[tail-1] in "\r\n\u2028\u2029"
            if (fresh) spoken = false
        }
        return write
    }

    // Closed numeric references only. Years and free-form bracketed prose stay independent.
    private fun citationEnd(t: String, start: Int): Int {
        if (start < 2 || t[start] != '[' || t[start-1] != ' ' || t[start-2] !in ".!?") return -1
        var i = start + 1
        while (i < t.length && i-start <= 3 && t[i] in '0'..'9') i++
        return if (i > start+1 && i < t.length && t[i] == ']') i+1 else -1
    }

    // A short standalone number can precede the next sentence. Keep its original offset.
    private fun afterNumber(text: String, next: Int): Int {
        var i = next
        while (i < text.length && i-next < 3 && text[i] in '0'..'9') i++
        return if (i > next && i < text.lastIndex && text[i] == ' ') i+1 else next
    }

    /** Additional starts for punctuation or endings ICU may miss. */
    fun suggest(text: String, next: Int): Boolean {
        val r = rules ?: return false
        if (next < 2 || next >= text.length || text[next-1] != ' ') return false
        val prev = text[next-2]
        if (prev == ']' && r.flags and 512 != 0 && text[next].isUpperCase()) {
            for (gap in 4..6) if (citationEnd(text, next-gap) == next-1) return true
        }
        if (r.flags and 2048 != 0 && prev in "\u00bb\"" && next >= 4 &&
            text[next-3].isWhitespace() && text[next-4] in ".!?" &&
            text[afterNumber(text, next)].isUpperCase()) return true
        // A long word before the full stop reduces confusion with abbreviated titles.
        if (prev == '.' && r.flags and 4096 != 0 && next >= 8 &&
            text[next] in 'a'..'z' && (3..8).all { text[next-it].isLetter() }) return true
        if (r.flags and 8192 != 0 && prev in ".!?" && text[next] in "–—" &&
            next+1 < text.length && text[next+1].isUpperCase()) return true
        if (r.flags and 1024 != 0 && prev in ".!?" && text[next] in "-\u2013\u2014" &&
            next+1 < text.length && text[next+1].isUpperCase()) return true
        if (r.flags and 32 != 0) {
            val start = afterNumber(text, next)
            if (text[start] !in '가'..'힣') return false
            if (start != next) return next >= 4 && text.substring(next-4,next-1) in r.numbered
            if (!r.matchesEnding(text, next-1)) return false
            return text.length-next < 2 || text.substring(next,next+2) !in r.links
        }
        if (prev == '\u2026' && r.flags and 8 != 0 && text[next].isUpperCase()) return true
        if (prev !in ".!?\u2026") return false
        if (r.flags and 16 != 0 && text.startsWith(",,", next)) return true
        return r.flags and 4 != 0 && text.length-next >= 3 && text[next] in "-\u2013\u2014" &&
            text[next+1] == ' ' && text[next+2].isUpperCase()
    }

    private fun inlinePunctuation(text: String, next: Int): Boolean {
        if (text[next-1] == '?') {
            var i = next
            while (i < text.length && i-next < 32 && (text[i] in 'a'..'z' ||
                    text[i] in 'A'..'Z' || text[i] in '0'..'9' || text[i] == '_')) i++
            if (i > next && i < text.length && text[i] == '=') return true
        }
        return text[next] == ')' && text[next-1] in "!?."
    }

    /** Apply after a caller's ICU splitter, at the next non-whitespace character. */
    fun keep(text: String, next: Int): Boolean {
        val r = rules ?: return true
        if (next <= 0 || next >= text.length) return true
        if (inlinePunctuation(text, next)) return false
        // An isolated leading question mark attached to a word is not a whole utterance.
        if (r.flags and 1024 != 0 && text[next-1] == '?' && text[next].isLetter() &&
            (next == 1 || text[next-2].isWhitespace())) return false
        var end = next
        while (end > 0 && text[end - 1].isWhitespace()) {
            if (text[end - 1] in "\r\n\u2028\u2029") return true
            end--
        }
        if (end == 0 || end == next) return true
        val last = text[end - 1]
        if (last == '.' && end in 2..3 && text[0] in '0'..'9' &&
            (end == 2 || text[1] in '0'..'9')) return false
        if (last == ')' && end >= 3 && text[end-3] == '(' && text[end-2] in "!?") return false
        if (end >= 5 && ((last == ')' && text[end-5] == '(') ||
                (last == ']' && text[end-5] == '[' && !text[next].isUpperCase())) &&
            text.startsWith("...", end-4)) return false
        if (r.flags and 512 != 0 && last == ']' && end >= 4 && text[end-2] == '.' &&
            text[end-3].isUpperCase() && text[end-4] in "[ " && text[next].isUpperCase()) return false
        if (r.flags and 512 != 0 && citationEnd(text, next) > 0) return false
        if (r.flags and 2048 != 0 && last in ".!?" && text[next] in "\u00bb\"" &&
            (next+1 == text.length || text[next+1].isWhitespace() || text[next+1] == '.')) return false
        if (last in ".!?\u2026") {
            if (r.flags and 16 != 0 && text.startsWith("''", next)) return false
            val closer = (r.flags and 64 != 0 && text[next] == '\u201d') ||
                (r.flags and 128 != 0 && text[next] == '"')
            if (closer && (next+1 == text.length || text[next+1].isWhitespace())) return false
        }
        if (last in "”’»\"'“" && end >= 2 && text[end - 2] in "!?؟") {
            val following = wordAfter(text, next)
            if (r.flags and 512 != 0 && text[next].isUpperCase()) {
                val space = next + following.length
                if (space < text.length && text[space] == ' ' &&
                    wordAfter(text, space+1) in r.bareSpeech) return false
            }
            return following !in r.attributes
        }
        if (last == '!' || last == '?') return r.flags and 512 != 0 || r.bareSpeech.isEmpty() || wordAfter(text, next) !in r.bareSpeech
        if (last != '.') return true
        if (end >= 2 && text[end - 2].isDigit()) return r.ordinals.isEmpty() || wordAfter(text, next) !in r.ordinals
        var first = end - 1
        while (first > 0 && (text[first - 1].wordChar() || text[first - 1] == '.')) {
            if (end - first >= 16) return true
            first--
        }
        val word = text.substring(first, end - 1)
        if (word.isEmpty()) return true
        if (word in r.continuations) return false
        if (word in r.references && (text[next].isDigit() || ROMAN.matches(wordAfter(text, next)))) return false
        val cp = text.codePointAt(next)
        if (!Character.isUpperCase(cp) && !(r.uncased && Character.isLetter(cp))) return true
        if (word in r.titles) return false
        if (first > 0 && text[first-1].isDigit()) return true
        return !(r.initials && word.indices.all { if (it % 2 == 0) word[it].isUpperCase() else word[it] == '.' }
            && word.length % 2 == 1)
    }

    private fun Char.wordChar() = isLetter() || Character.getType(this) in 6..8

    private fun wordAfter(text: String, next: Int): String {
        var end = next
        while (end < text.length && end - next < 32 && (text[end].wordChar() ||
                (rules?.flags?.and(2048) == 2048 && end-next == 1 &&
                 text[next] == 's' && text[end] in "'’"))) end++
        return text.substring(next, end)
    }

    companion object {
        private val ROMAN = Regex("[IVXLCDM]+")
        const val VERSION = "0.1-experimental"
        @JvmStatic fun supports(tag: String): Boolean = Locale.forLanguageTag(tag).language in packs
    }
}

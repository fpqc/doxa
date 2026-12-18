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
    val flags: Int = 0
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

    val needsSuggestions = rules != null && rules.flags and 60 != 0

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
            if (original != result.size) return result.distinct().sorted().toIntArray()
        }
        return result.toIntArray()
    }

    /** Additional starts for punctuation or endings ICU may miss. */
    fun suggest(text: String, next: Int): Boolean {
        val r = rules ?: return false
        if (next < 2 || next >= text.length || text[next-1] != ' ') return false
        val prev = text[next-2]
        if (r.flags and 32 != 0 && text[next] in '\uac00'..'\ud7a3' && !text.startsWith("\ud574\ub3c4", next)) {
            return r.matchesEnding(text, next-1)
        }
        if (prev == '\u2026' && r.flags and 8 != 0 && text[next].isUpperCase()) return true
        if (prev !in ".!?\u2026") return false
        if (r.flags and 16 != 0 && text.startsWith(",,", next)) return true
        return r.flags and 4 != 0 && text.length-next >= 3 && text[next] in "-\u2013\u2014" &&
            text[next+1] == ' ' && text[next+2].isUpperCase()
    }

    /** Apply after a caller's ICU splitter, at the next non-whitespace character. */
    fun keep(text: String, next: Int): Boolean {
        val r = rules ?: return true
        if (next <= 0 || next >= text.length) return true
        var end = next
        while (end > 0 && text[end - 1].isWhitespace()) {
            if (text[end - 1] in "\r\n\u2028\u2029") return true
            end--
        }
        if (end == 0 || end == next) return true
        val last = text[end - 1]
        if (last in ".!?\u2026") {
            if (r.flags and 16 != 0 && text.startsWith("''", next)) return false
            val closer = (r.flags and 64 != 0 && text[next] == '\u201d') ||
                (r.flags and 128 != 0 && text[next] == '"')
            if (closer && (next+1 == text.length || text[next+1].isWhitespace())) return false
        }
        if (last in "”’»\"'“" && end >= 2 && text[end - 2] in "!?؟") {
            return wordAfter(text, next) !in r.attributes
        }
        if (last == '!' || last == '?') return r.bareSpeech.isEmpty() || wordAfter(text, next) !in r.bareSpeech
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
        while (end < text.length && end - next < 32 && text[end].wordChar()) end++
        return text.substring(next, end)
    }

    companion object {
        private val ROMAN = Regex("[IVXLCDM]+")
        const val VERSION = "0.1-experimental"
        @JvmStatic fun supports(tag: String): Boolean = Locale.forLanguageTag(tag).language in packs
    }
}

package com.aryan.reader.paginatedreader

/** Parsed once per declaration. The empty list implements none while depth still changes. */
class CssQuotationPairs private constructor(private val marks: List<String>) {
    internal fun at(depth: Int, close: Boolean): String {
        if (marks.isEmpty()) return ""
        val pair = depth.coerceAtMost(marks.size / 2 - 1)
        return marks[2 * pair + if (close) 1 else 0]
    }

    companion object {
        internal val english = CssQuotationPairs(listOf("“", "”", "‘", "’"))
        internal val auto = english
        private val french = CssQuotationPairs(listOf("«\u00a0", "\u00a0»", "“", "”"))
        private val german = CssQuotationPairs(listOf("„", "“", "‚", "‘"))
        private val japanese = CssQuotationPairs(listOf("「", "」", "『", "』"))

        internal fun language(tag: String): CssQuotationPairs =
            when (tag.trim().substringBefore('-').substringBefore('_').lowercase()) {
                "fr" -> french
                "de" -> german
                "ja" -> japanese
                else -> english
            }
        private val none = CssQuotationPairs(emptyList())

        internal fun parse(value: String): CssQuotationPairs? {
            val raw = value.trim()
            if (raw.equals("auto", true)) return auto
            if (raw.equals("none", true)) return none
            val result = mutableListOf<String>()
            var i = 0
            while (i < raw.length) {
                val delimiter = raw[i++]
                if (delimiter != '"' && delimiter != '\'') return null
                val start = i
                while (i < raw.length && raw[i] != delimiter) {
                    if (raw[i] == '\\') i++
                    i++
                }
                if (i >= raw.length) return null
                result += decodeCssStringToken(raw.substring(start, i++))
                while (i < raw.length && raw[i].isWhitespace()) i++
            }
            if (result.isEmpty() || result.size % 2 != 0) return null
            return CssQuotationPairs(result)
        }
    }
}

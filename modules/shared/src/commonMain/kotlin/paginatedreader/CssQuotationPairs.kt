package io.github.fpqc.doxa.paginatedreader

/** Parsed once per declaration. The empty list implements none while depth still changes. */
class CssQuotationPairs private constructor(private val marks: List<String>) {
    internal fun at(depth: Int, close: Boolean): String {
        if (marks.isEmpty()) return ""
        val pair = depth.coerceAtMost(marks.size / 2 - 1)
        return marks[2 * pair + if (close) 1 else 0]
    }

    companion object {
        internal val english = CssQuotationPairs(listOf("“", "”", "‘", "’"))
        // The CSS keyword is a sentinel, never a resolved language.
        internal val auto = CssQuotationPairs(emptyList())
        private val french = CssQuotationPairs(listOf("\u00ab\u00a0", "\u00a0\u00bb", "\u201c", "\u201d"))

        // Unicode CLDR 48 delimiters.json, grouped by identical pairs. See docs/licensing/LICENSE-UNICODE.
        // English-equivalent base languages use the fixed default. Keep French publishing spaces.
        private val locales by lazy { buildMap<String, CssQuotationPairs> {
            fun register(marks: String, tags: String) {
                val value = CssQuotationPairs(marks.map { it.toString() })
                for (tag in tags.split(' ')) put(tag, value)
            }
            register("«»«»", "ht hy oc yav")
            register("«»‘’", "dua el-polyton ksf nb nn no rw")
            register("«»“”", "ast blo bm br ca ca-es-valencia cv dyo el es-us eu ewo ie it kab kk lij mg mua nnh pms pt-ao pt-ch pt-cv pt-gq pt-gw pt-lu pt-mo pt-mz pt-pt pt-st pt-tl sc sg ti")
            register("«»„“", "bas be bua ky os ru sah tyv uk")
            register("«»„”", "shi zgh")
            register("«»‹›", "am az-arab az-cyrl fa gsw jgo kkj mzn rm sdh wae")
            register("»«›‹", "kk-arab ug")
            register("‘’‘’", "nl")
            register("‘’“”", "fur ia ti-er tn")
            register("“’“”", "st")
            register("“”«»", "eo")
            register("“”‘’", "bm-nkoo ff-adlm uz-arab uz-cyrl")
            register("“”’‘", "uz")
            register("“”“”", "tk")
            register("”“’‘", "ar lld ms-arab syr ur")
            register("””’’", "fi he lag rn se sn sv yi")
            register("„“«»", "ka")
            register("„“‚‘", "bs-cyrl cs de dsb et hr hsb is ksh lb luy mk nds sk sl")
            register("„“„“", "bg lt prg sgs")
            register("„”«»", "nmg pl ro")
            register("„”»«", "hu szl")
            register("„”‘’", "bs")
            register("„”’’", "sr")
            register("„”‚’", "agq ff")
            register("「」『』", "ja yue zh-hant")
        } }

        internal fun language(tag: String): CssQuotationPairs {
            val normalized = tag.trim().lowercase().replace('_', '-')
            val base = normalized.substringBefore('-')
            if (base == "en" || base.isEmpty()) return english
            if (base == "fr") return french
            val parts = normalized.split('-').takeWhile { it.length != 1 }
            val script = parts.getOrNull(1)?.takeIf { it.length == 4 }
            val region = parts.drop(1).firstOrNull { it.length == 2 || (it.length == 3 && it.all(Char::isDigit)) }
            if (base == "zh" && script == null && region in listOf("tw", "hk", "mo")) return locales.getValue("zh-hant")
            locales[normalized]?.let { return it }
            if (script != null) locales["$base-$script"]?.let { return it }
            if (region != null) locales["$base-$region"]?.let { return it }
            return locales[base] ?: english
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

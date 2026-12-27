package io.github.fpqc.doxa.epub

import io.github.fpqc.doxa.shared.reader.decodeMobileEpubUrl
import io.github.fpqc.doxa.shared.reader.resolveMobileEpubReference
import java.io.File
import org.jsoup.Jsoup

/**
 * Locates a fragment anchor inside one of the book's chapter documents.
 *
 * A renderer can only jump to an anchor that the chapter it is showing actually defines.
 * EPUB chapters keep their HTML in files rather than in memory and an office import gives
 * none of its pages a `baseHref`, so when a link's path resolves to a chapter that does not
 * contain the anchor, the anchor itself is the only identity left to follow.
 */
internal object EpubFragmentLookup {

    /** Chapter paths are already decoded archive names. Split href delimiters before
     * decoding, and keep literal plus signs (EPUB hrefs aren't HTML form values). */
    fun resolveHref(owner: String, href: String): Pair<String, String?> {
        fun decode(value: String) = decodeMobileEpubUrl(value.replace("+", "%2B"))
        val reference = decode(href.substringBefore('#').substringBefore('?'))
        val fragment = href.substringAfter('#', "").takeIf { it.isNotEmpty() }?.let(::decode)
        val path = if (reference.isEmpty()) owner else resolveMobileEpubReference(owner, reference)
        return path.trimStart('/') to fragment
    }

    /**
     * Index of the chapter that defines [anchor]: [preferredIndex] when it does, otherwise
     * the first chapter that does. Null when no chapter defines it, which leaves the caller
     * free to keep its existing fallback.
     */
    fun findChapterIndexContainingAnchor(
        chapters: List<EpubChapter>,
        extractionBasePath: String,
        anchor: String,
        preferredIndex: Int? = null,
    ): Int? {
        if (anchor.isBlank()) return null
        preferredIndex?.let { index ->
            if (chapterContainsAnchor(chapters.getOrNull(index), extractionBasePath, anchor)) return index
        }
        chapters.forEachIndexed { index, chapter ->
            if (index == preferredIndex) return@forEachIndexed
            if (chapterContainsAnchor(chapter, extractionBasePath, anchor)) return index
        }
        return null
    }

    fun chapterContainsAnchor(chapter: EpubChapter?, extractionBasePath: String, anchor: String): Boolean {
        if (chapter == null || anchor.isBlank()) return false
        val html = chapter.htmlContent.takeIf(String::isNotEmpty)
            ?: runCatching { File(extractionBasePath, chapter.htmlFilePath).readText() }.getOrNull()
            ?: return false
        return containsAnchor(html, anchor)
    }

    fun containsAnchor(html: String, anchor: String): Boolean {
        // A text prefilter keeps the book-wide fallback cheap. Use real attributes
        // for candidates so data-id and a differently cased id can't steal the jump.
        if (!html.contains(anchor) && !html.contains("&#") && anchor.none { it in "&<>\"'" }) return false
        val doc = Jsoup.parse(html)
        return doc.getElementById(anchor) != null || doc.select("a[name]").any { it.attr("name") == anchor }
    }
}

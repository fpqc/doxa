package io.github.fpqc.doxa.shared.reader

fun epub3TocNodes(
    manifest: Collection<MobileEpubManifestItem>,
    archiveText: (String) -> String?
): List<MobileEpubNcxNavigationNode> {
    val whitespace = Regex("""\s+""")
    val navPath = manifest.firstOrNull { "nav" in it.properties.split(whitespace) }?.absPath
        ?: return emptyList()
    val manifestPaths = manifest.map { it.absPath }.toSet()
    val document = archiveText(navPath)?.removePrefix("\uFEFF")?.let(::parseSharedXmlDocument)
        ?: return emptyList()
    val toc = document.descendants("nav").firstOrNull {
        "toc" in it.attribute("epub:type").orEmpty().split(whitespace)
    } ?: return emptyList()

    fun listNodes(parent: SharedXmlDocumentNode): List<MobileEpubNcxNavigationNode> {
        val list = parent.children.firstOrNull { it.localName == "ol" } ?: return emptyList()
        return list.children.filter { it.localName == "li" }.mapNotNull { item ->
            val children = listNodes(item)
            val heading = item.children.firstOrNull { it.localName == "a" || it.localName == "span" }
            val href = heading?.attribute("href")?.decodeEpubEntities()?.trim().orEmpty()
            val path = href.substringBefore('#').substringBefore('?')
            // A grouping label without a link opens its first listed section.
            val target = when {
                href.isEmpty() -> children.firstOrNull()?.absolutePath
                path.isEmpty() -> navPath
                else -> safeEpubPathOrNull(resolveMobileEpubPackagePath(navPath, path, manifestPaths))
            } ?: return@mapNotNull null
            MobileEpubNcxNavigationNode(
                label = heading?.textContent()?.decodeEpubEntities()?.trim()?.replace(whitespace, " "),
                absolutePath = target,
                fragmentId = if (href.isEmpty()) children.firstOrNull()?.fragmentId else
                    href.substringAfter('#', "").takeIf(String::isNotEmpty)?.let(::decodeMobileEpubHrefComponent),
                children = children
            )
        }
    }
    return listNodes(toc)
}

/** Shared by navigation, archive lookup and synchronized narration. */
internal fun safeEpubPathOrNull(path: String): String? {
    if (path.startsWith('/')) return null
    val parts = ArrayDeque<String>()
    path.replace('\\', '/').split('/').forEach { part ->
        when (part) {
            "", "." -> Unit
            ".." -> if (parts.isEmpty()) return null else parts.removeLast()
            else -> {
                if ('\u0000' in part) return null
                parts.addLast(part)
            }
        }
    }
    return parts.joinToString("/").takeIf(String::isNotBlank)
}

internal fun String.percentDecodeEpubPath(): String {
    val output = ArrayList<Byte>(length)
    var index = 0
    while (index < length) {
        val char = this[index]
        if (char == '%' && index + 2 < length) {
            val value = substring(index + 1, index + 3).toIntOrNull(16)
            if (value != null) {
                output += value.toByte()
                index += 3
                continue
            }
        }
        output += char.toString().encodeToByteArray().toList()
        index++
    }
    return output.toByteArray().decodeToString()
}

internal fun String.decodeEpubEntities(): String {
    return replace(Regex("&#(?:x([0-9a-fA-F]+)|([0-9]+));")) { match ->
        val codePoint = match.groupValues[1].takeIf(String::isNotBlank)?.toIntOrNull(16)
            ?: match.groupValues[2].toIntOrNull()
        codePoint?.takeIf { it in 0..0x10FFFF && it !in 0xD800..0xDFFF }?.let(::epubCodePointToString) ?: match.value
    }.replace(Regex("&([A-Za-z][A-Za-z0-9]+);")) { match ->
        EpubNamedEntities[match.groupValues[1].lowercase()] ?: match.value
    }
}

private val EpubNamedEntities = mapOf(
    "nbsp" to " ", "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
    "ensp" to " ", "emsp" to " ", "thinsp" to " ", "shy" to "", "ndash" to "–", "mdash" to "—",
    "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "laquo" to "«", "raquo" to "»",
    "hellip" to "…", "bull" to "•", "middot" to "·", "copy" to "©", "reg" to "®", "trade" to "™"
)

private fun epubCodePointToString(codePoint: Int): String {
    if (codePoint <= 0xFFFF) return codePoint.toChar().toString()
    val value = codePoint - 0x10000
    return charArrayOf(((value ushr 10) + 0xD800).toChar(), ((value and 0x3FF) + 0xDC00).toChar()).concatToString()
}

internal fun String.normalizeEpubWhitespace(): String {
    return replace('\u0000', ' ')
        .replace(Regex("[ \\t\\x0B\\f\\r]+"), " ")
        .replace(Regex(" *\\n *"), "\n")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
}

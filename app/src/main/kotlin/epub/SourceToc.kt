package io.github.fpqc.doxa.epub

/** One occurrence in the original reading order. Repeated paths keep distinct indices. */
@kotlinx.serialization.Serializable
data class SourceDocument(
    val index: Int,
    val path: String,
    val title: String,
    val contentPath: String = path,
) {
    init {
        require(index >= 0 && path.isNotBlank())
    }

    internal val start get() = SourcePoint(index, 0)
}

/** UTF-16 offset in the document's logical text. The order key is sparse,
 * so comparing two points never requires opening intervening files. */
internal data class SourcePoint(val sourceIndex: Int, val offset: Int) : Comparable<SourcePoint> {
    init {
        require(sourceIndex >= 0 && offset >= 0)
    }

    val ordinal: Long get() = (sourceIndex.toLong() shl 32) or offset.toLong()
    override fun compareTo(other: SourcePoint) = ordinal.compareTo(other.ordinal)
}

internal data class TocSection(
    val title: String,
    val depth: Int,
    val start: SourcePoint,
    val missingFragment: String? = null,
    val entry: EpubTocEntry? = null,
)

/** The drawer follows the publisher's order. Previous/next and active labels
 * follow source order. At a shared start the deepest label wins. */
internal class SourceToc private constructor(val rows: List<TocSection>) {
    private val markers = rows.groupBy { it.start }.values
        .map { sameStart -> sameStart.maxBy { it.depth } }.sortedBy { it.start }

    fun target(path: String, fragment: String?): TocSection? = rows.firstOrNull {
        it.entry?.absolutePath == path && it.entry.fragmentId == fragment
    }

    fun active(point: SourcePoint): TocSection? {
        val found = markers.binarySearchBy(point) { it.start }
        return markers.getOrNull(if (found >= 0) found else -found - 2)
    }

    fun next(point: SourcePoint): TocSection? {
        val found = markers.binarySearchBy(point) { it.start }
        return markers.getOrNull(if (found >= 0) found + 1 else -found - 1)
    }

    fun previous(point: SourcePoint): TocSection? {
        val found = markers.binarySearchBy(point) { it.start }
        return markers.getOrNull(if (found >= 0) found - 1 else -found - 2)
    }

    companion object {
        /** A window needs its own markers and the last section inherited
         * from an earlier document. Do not resolve unrelated fragments. */
        suspend fun window(
            spine: SourceSpine, index: Int, anchors: suspend (Int) -> Map<String, Int>
        ): SourceToc {
            val paths = spine.navigation.mapTo(mutableSetOf()) { it.absolutePath }
            val previous = spine.files.asSequence().take(index)
                .distinctBy { it.path }.lastOrNull { it.index < index && it.path in paths }?.index
            val needed = setOfNotNull(index, previous)
            val resolved = mutableMapOf<Int, Map<String, Int>>()
            val fragments = spine.navigation.filter { !it.fragmentId.isNullOrBlank() }.map { it.absolutePath }.toSet()
            for (i in needed) if (spine.files[i].path in fragments) resolved[i] = anchors(i)
            val toc = resolve(spine.files, spine.navigation, emptyList()) {
                resolved[it.index].orEmpty().asSequence().map { entry -> entry.toPair() }
            }
            return SourceToc(toc.rows.filter { it.start.sourceIndex in needed })
        }

        /** Input paths are archive-absolute, decoded by the package parser.
         * Anchors are offsets in source order, supplied by the text producer.
         * Resolve each referenced file once and retain only its TOC targets. */
        fun resolve(
            documents: List<SourceDocument>,
            nav: List<EpubTocEntry>,
            ncx: List<EpubTocEntry>,
            anchors: (SourceDocument) -> Sequence<Pair<String, Int>>,
        ): SourceToc {
            val paths = mutableMapOf<String, SourceDocument>()
            documents.forEachIndexed { i, source ->
                require(source.index == i)
                paths.putIfAbsent(source.path, source)
            }
            val entries = nav.ifEmpty { ncx }.filter { it.absolutePath in paths }
            if (entries.isEmpty()) return SourceToc(documents.map { TocSection(it.title, 0, it.start) })
            val points = mutableMapOf<Pair<String, String>, SourcePoint>()
            for ((path, targets) in entries.groupBy { it.absolutePath }) {
                val source = paths.getValue(path)
                val wanted = targets.mapNotNull { it.fragmentId?.takeIf(String::isNotBlank) }.toMutableSet()
                if (wanted.isEmpty()) continue
                for ((id, offset) in anchors(source)) {
                    if (wanted.remove(id)) points[path to id] = SourcePoint(source.index, offset)
                    if (wanted.isEmpty()) break
                }
            }
            return SourceToc(entries.map { row ->
                val id = row.fragmentId?.takeIf(String::isNotBlank)
                val point = id?.let { points[row.absolutePath to it] }
                TocSection(row.label, row.depth, point ?: paths.getValue(row.absolutePath).start,
                    missingFragment = id.takeIf { point == null }, entry = row)
            })
        }
    }
}

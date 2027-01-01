package io.github.fpqc.doxa.shared.pdf

private class ReflowNotes(pageNumber: Int, visibleLines: List<SharedPdfReflowTextLine>, baseSize: Float) {
    val notes = LinkedHashMap<String, MutableList<SharedPdfReflowTextLine>>()
    val noteLines = HashSet<SharedPdfReflowTextLine>()

    init {
        // Notes are recognised before the page is measured: a note sits at the foot in small type and
        // would otherwise move the page's margins, line pitch and column vote. A note is collected from
        // its marker at the body's left edge below the body; its lines leave reading order here and are
        // written once after the body, where the note was printed.
        val noteTypeCeiling = baseSize * FOOTNOTE_CUE_SIZE_RATIO
        val bodyTypeLines = visibleLines.filter { it.hasGeometry && it.maxSize > noteTypeCeiling }
        // A page of notes alone has no body line to take the edge from; the page's own leftmost text
        // still starts its notes flush left.
        val textLeft = bodyTypeLines.minOfOrNull { it.startX }
            ?: visibleLines.filter { it.hasGeometry }.minOfOrNull { it.startX }
            ?: Float.NaN
        val lowestBodyBaseline = bodyTypeLines.minOfOrNull { it.baselineY } ?: Float.NaN
        var current: String? = null
        var previousNoteLine: SharedPdfReflowTextLine? = null
        visibleLines.forEach { line ->
            val marker = if (textLeft.isFinite()) {
                noteMarkerLabel(line, baseSize, textLeft, lowestBodyBaseline)
            } else {
                null
            }
            val previousNote = previousNoteLine
            val continuesNote = marker == null && previousNote != null &&
                line.hasGeometry && line.maxSize <= noteTypeCeiling &&
                line.baselineY < previousNote.baselineY &&
                previousNote.baselineY - line.baselineY <= baseSize * 2.5f &&
                line.startX - textLeft <= maxOf(baseSize * 2.5f, 8f)
            when {
                marker != null -> {
                    val body = line.dropLeadingChars(marker.length)
                    notes.getOrPut(marker) { mutableListOf() } += body
                    current = marker
                    previousNoteLine = line
                    noteLines += line
                }
                continuesNote -> {
                    val label = current ?: return@forEach
                    notes.getValue(label) += line
                    previousNoteLine = line
                    noteLines += line
                }
                else -> previousNoteLine = null
            }
        }
    }

    // Every label the page has a note for gets its target before the body starts, so a reference is
    // a link from the first line. The page number keeps the ids unique across the whole document: a
    // note is printed with "1" again on every page, so a bare label would collide.
    val targets: Map<String, String> = LinkedHashMap<String, String>().apply {
        notes.keys.forEachIndexed { index, label ->
            put(label, "reflow-note-$pageNumber-${index + 1}")
        }
    }
}

private fun inReadingOrder(
    pageElements: List<SharedPdfReflowPageElement>,
    layout: SharedPdfReflowLineLayout,
): List<SharedPdfReflowPageElement> {
    if (layout.columnCount < 2) return pageElements
    val placed = mutableListOf<SharedPdfReflowTextElement>()
    val unplaced = mutableListOf<SharedPdfReflowPageElement>()
    for (element in pageElements) {
        if (element is SharedPdfReflowTextElement) placed += element else unplaced += element
    }
    // Keep the original stable column order, then append elements without placement.
    return placed.sortedBy { layout.columnOf(it.line) } + unplaced
}

/**
 * One page, in reading order, with exactly one block open at a time.
 *
 * The old emitter tracked `inParagraph` / `inUl` / `inOl` / `inLi` separately and let every "break"
 * line (heading, bullet, number, rule, image) call `closeParagraph()` without closing an open list
 * item, so body text after a list was written nowhere — dropped, not mis-styled. [OpenBlock] makes
 * that unrepresentable, and a body line can only continue a block that is still open.
 *
 * Paragraph logic is geometry-first (see [SharedPdfReflowLineLayout]); a page without boxes degrades
 * to one paragraph per visual line, which is the old safe path.
 */
internal class PdfReflowPageWriter(
    page: SharedPdfReflowPage,
    visibleLines: List<SharedPdfReflowTextLine>,
    baseSize: Float,
) {
    private val out = StringBuilder()
    private val footnotes = ReflowNotes(page.pageNumber, visibleLines, baseSize)
    private val targets = footnotes.targets
    private val body = visibleLines.filterNot { it in footnotes.noteLines }
    private val visible = body.toSet()
    private val layout = SharedPdfReflowLineLayout.of(body, baseSize)
    private val elements = inReadingOrder(page.elements, layout)
    private val joins = ReflowLineJoins(visibleLines)
    private var openColumn = 0
    private var open = OpenBlock.NONE
    private var openList = OpenList.NONE

    private var previousBody: SharedPdfReflowTextLine? = null
    private var urlContinues = false
    /** The line that carried a standalone opening capital, whose following line continues its word. */
    private var lastDropCapLine: SharedPdfReflowTextLine? = null

    // The table being emitted: its rows, and how many of them are already out. A row is emitted whole
    // the first time any of its cells is reached, and the remaining cells are then skipped, so the
    // page is still walked element by element in its original order.
    private var openTable: List<List<SharedPdfReflowTextLine>>? = null
    private var rowsWritten = 0
    private fun closeTable() {
        if (openTable != null) out.append("</table>\n")
        openTable = null
        rowsWritten = 0
    }
    /** Emits rows up to and including the cell [line], whose run this cell continues. */
    private fun writeTableRowsThrough(line: SharedPdfReflowTextLine) {
        val rows = openTable ?: return
        while (rowsWritten < rows.size) {
            val row = rows[rowsWritten]
            rowsWritten++
            out.append("<tr>")
            row.forEach { cell ->
                out.append("<td style=\"text-align:left; padding:0.2em 0.6em;\">")
                out.append(cell.renderSpans(footnoteTargets = targets))
                out.append("</td>")
            }
            out.append("</tr>\n")
            if (row.any { it === line }) return
        }
    }

    private fun closeList() {
        if (openList != OpenList.NONE) out.append(if (openList == OpenList.UL) "</ul>\n" else "</ol>\n")
        openList = OpenList.NONE
    }
    private fun closeBlock() {
        when (open) {
            OpenBlock.PARAGRAPH -> out.append("</p>\n")
            OpenBlock.LIST_ITEM -> out.append("</li>\n")
            OpenBlock.NONE -> Unit
        }
        open = OpenBlock.NONE
    }
    private fun closeAll() {
        closeBlock()
        closeList()
        closeTable()
    }
    private fun openParagraph() {
        closeAll()
        out.append("<p>")
        open = OpenBlock.PARAGRAPH
    }

    /**
     * The lines continuing the paragraph that opens at [index].
     *
     * A capital that holds its own line sits on a baseline of its own, so the paragraph starts at the
     * line after it and runs on from there; a cap set beside the opening word shares that line's
     * baseline and the paragraph starts where the line does.
     */
    private fun paragraphAfter(index: Int): List<SharedPdfReflowTextLine> {
        val following = mutableListOf<SharedPdfReflowTextLine>()
        var previous: SharedPdfReflowTextLine? = null
        for (next in index + 1 until elements.size) {
            val line = (elements[next] as? SharedPdfReflowTextElement)?.line
                ?.takeIf { it in visible } ?: continue
            if (previous != null && !layout.continuesOpenBlock(line, previous)) break
            following += line
            previous = line
        }
        return following
    }

    fun write(pageStart: String): String {
        out.append(pageStart)
        elements.forEachIndexed { index, element ->
            if (layout.columnCount > 1 && element is SharedPdfReflowTextElement) {
                val column = layout.columnOf(element.line)
                if (column != openColumn) {
                    // A new column starts at its own top, so the previous column's last line is no longer
                    // "the line before" this one: without this reset the jump back up the page reads as a
                    // paragraph break and every column but the last would be split on its first line.
                    closeAll()
                    previousBody = null
                    openColumn = column
                }
            }
            when (element) {
                is SharedPdfReflowImageElement -> writeImage(element)
                is SharedPdfReflowTextElement -> if (element.line in visible) writeLine(index, element.line)
            }
        }
        closeAll()
        writeNotes(out, footnotes.notes, targets)
        out.append("</section>\n")
        return out.toString()
    }

    private fun writeImage(element: SharedPdfReflowImageElement) {
        closeAll()
        out.append("<div style=\"text-align:center; margin: 0.9em 0;\">\n")
        // The raster size is carried so the page reserves the image's space before the
        // bytes arrive: without it every figure reflows the text around it as it decodes.
        out.append(
            "<img src=\"data:${element.mimeType};base64,${element.base64Data}\" " +
                "width=\"${element.width}\" height=\"${element.height}\" " +
                "style=\"max-width:100%; height:auto;\"/>\n"
        )
        out.append("</div>\n")
    }

    private fun writeLine(index: Int, line: SharedPdfReflowTextLine) {
        // A table is read row by row, so however the cells are ordered coming in this cell
        // opens or extends it. Every other structure gives way to it: a cell is not a
        // paragraph, a heading or a list item, whatever its size or marker happens to be.
        val tableRow = layout.tableRowOf(line)
        if (tableRow != null) {
            if (openTable == null) {
                closeAll()
                out.append("<table style=\"border-collapse:collapse; margin:0.8em 0; width:100%;\">\n")
                openTable = layout.tableRows
            } else {
                closeBlock()
                closeList()
            }
            writeTableRowsThrough(line)
            previousBody = line
            return
        }
        // Strip only the marker and its separator from the rendered spans.
        val bullet = line.text.bulletPrefixLength()
        val number = NUMBERED_ITEM.find(line.text.trimStart())
        // An opening capital standing alone is as large as a title on purpose: the paragraph
        // it opens is body text, measured by the lines that follow it.
        val dropCap = layout.dropCapScaleOf(line) { paragraphAfter(index) }
        val heading = if (dropCap > 0f) 0 else layout.headingLevel(line.maxSize)

        when {
            layout.isRule(line) -> {
                closeAll()
                out.append("<hr>\n")
            }

            heading > 0 -> {
                closeAll()
                val rendered = line.renderSpans(
                    insideHeading = true,
                    footnoteTargets = targets
                )
                out.append("<h$heading>$rendered</h$heading>\n")
            }

            bullet > 0 -> writeItem(line, OpenList.UL, bullet)
            number != null -> writeItem(line, OpenList.OL, number.range.last + 1)
            else -> writeBody(line, dropCap)
        }
    }

    private fun writeItem(line: SharedPdfReflowTextLine, list: OpenList, markerLength: Int) {
        closeBlock()
        if (openList != list) {
            closeList()
            out.append(if (list == OpenList.UL) "<ul>\n" else "<ol>\n")
            openList = list
        }
        out.append("<li>").append(line.renderSpans(stripLeading = markerLength, footnoteTargets = targets))
        urlContinues = false
        open = OpenBlock.LIST_ITEM
        previousBody = line
    }

    private fun writeBody(line: SharedPdfReflowTextLine, dropCap: Float) {
        // The block that is open *now*, before this line can change it.
        val openBlock = open
        val previous = previousBody
        val continues = previous != null && openBlock != OpenBlock.NONE &&
            layout.continuesOpenBlock(line, previous, isListItem = openBlock == OpenBlock.LIST_ITEM)
        val rendered = line.renderSpans(
            footnoteTargets = targets,
            dropCapScale = if (continues) 0f else dropCap
        )
        if (continues) {
            // A standalone opening capital is the first letter of the next line's word,
            // so that line continues the word rather than starting a new one.
            val afterStandaloneDropCap = previous === lastDropCapLine &&
                previous.text.trim().length == 1
            val join = joins.between(previous.text, line.text, urlContinues)
            urlContinues = join == LineJoin.URL && line.text.none(Char::isWhitespace)
            when (join) {
                LineJoin.SPACED -> if (!afterStandaloneDropCap) out.append(" ")
                LineJoin.WRAP -> out.replaceWrapHyphen(keep = false)
                LineJoin.URL, LineJoin.COMPOUND -> out.replaceWrapHyphen(keep = true)
                LineJoin.TIGHT -> Unit
            }
            out.append(rendered)
        } else {
            urlContinues = false
            openParagraph()
            out.append(rendered)
        }
        previousBody = line
        if (dropCap > 0f) lastDropCapLine = line
    }

    /**
     * The page's notes, under a rule, marked so the reader can style them apart from the body.
     *
     * The note keeps the label it was printed with: the text's reference links to this marker by its note
     * id, while the note itself carries the number the page actually shows.
     */
    private fun writeNotes(
        out: StringBuilder,
        notes: Map<String, List<SharedPdfReflowTextLine>>,
        targets: Map<String, String>
    ) {
        if (notes.isEmpty()) return
        out.append("<div class=\"footnotes\">\n")
        out.append("<hr/>\n")
        notes.forEach { (label, lines) ->
            out.append("<p id=\"${targets.getValue(label)}\">")
            out.append("<sup>${label.escapeSharedPdfReflowHtml()}</sup>\u00A0")
            out.append(
                lines.map { it.renderSpans(footnoteTargets = targets).trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
            )
            out.append("</p>\n")
        }
        out.append("</div>\n")
    }

    private enum class OpenBlock { NONE, PARAGRAPH, LIST_ITEM }

    private enum class OpenList { NONE, UL, OL }
}

/**
 * @param stripLeading characters of a list marker to drop from the front of the line.
 */
private fun SharedPdfReflowTextLine.renderSpans(
    insideHeading: Boolean = false,
    stripLeading: Int = 0,
    /** Reference targets by note label, once the page's notes are known. */
    footnoteTargets: Map<String, String> = emptyMap(),
    /** Scale of an opening capital, or 0 when this line does not open a paragraph. */
    dropCapScale: Float = 0f
): String {
    val out = StringBuilder()
    var remaining = stripLeading
    var isFirstSpan = true
    spans.forEach { span ->
        var text = span.text
        if (remaining > 0) {
            val drop = minOf(remaining, text.length)
            text = text.substring(drop)
            remaining -= drop
        }
        // Whitespace stays outside the emphasis tags, and only it does: slicing the escaped string by
        // indexOf lost the last character of a span whose text ended in a space (" d" came back as " ").
        val firstNonSpace = text.indexOfFirst { !it.isWhitespace() }
        if (firstNonSpace < 0) {
            out.append(text.escapeSharedPdfReflowHtml())
            return@forEach
        }
        val lastNonSpace = text.indexOfLast { !it.isWhitespace() }
        out.append(text.substring(0, firstNonSpace).escapeSharedPdfReflowHtml())
        val tags = when {
            insideHeading -> emptyList()
            span.isBold && span.isItalic -> listOf("strong", "em")
            span.isBold -> listOf("strong")
            span.isItalic -> listOf("em")
            else -> emptyList()
        }
        tags.forEach { out.append("<$it>") }
        val run = text.substring(firstNonSpace, lastNonSpace + 1).escapeSharedPdfReflowHtml()
        val target = span.cue?.let { footnoteTargets[it.label] }
        // A drop cap is the paragraph's first letter, set by a class because imported HTML drops inline
        // styles: the stylesheet in the header carries the size.
        val opensParagraph = isFirstSpan && dropCapScale > 0f && !insideHeading && stripLeading == 0
        isFirstSpan = false
        when {
            opensParagraph -> out.append(
                "<span class=\"dropcap dropcap-${dropCapClassSuffix(dropCapScale)}\">$run</span>"
            )
            target != null -> out.append("<sup><a href=\"#$target\">$run</a></sup>")
            span.cue != null -> out.append("<sup>$run</sup>")
            else -> out.append(run)
        }
        tags.asReversed().forEach { out.append("</$it>") }
        out.append(text.substring(lastNonSpace + 1).escapeSharedPdfReflowHtml())
    }
    return out.toString()
}

// Edit only the last glyph of an actual continuation, even inside nested emphasis.
private fun StringBuilder.replaceWrapHyphen(keep: Boolean) {
    val hyphenChars = charArrayOf('-', '\u2010', '\u00AD')
    var index = length - 1
    while (index >= 0) {
        val last = get(index)
        if (last in hyphenChars) {
            if (keep) {
                if (last == '\u00AD') set(index, '-')
            } else deleteCharAt(index)
            return
        }
        if (last == '>') {
            val open = lastIndexOf("<", index)
            if (open < 0) return
            index = open - 1
            continue
        }
        return
    }
}

/** A list marker and the separator after it; the item's own text starts where the match ends. */
private val NUMBERED_ITEM = Regex("""^(?:\(\d{1,3}\)|\d{1,3}[.)]|\(?[a-zA-Z][.)])\s+""")

private val BULLET_GLYPHS = charArrayOf(
    '\u2022', '\u25AA', '\u25E6', '\u2013', '\u2014', '\u00B7', '\u2043', '\u25CF', '\u2023', '\u2219'
)

/**
 * Length of the bullet marker plus the space that follows it, or 0.
 *
 * The separator is part of the marker: leaving the space behind produced `<li> alpha</li>`, which the
 * reader renders with a gap after the marker because `<li>` is not whitespace-collapsing.
 */
private fun String.bulletPrefixLength(): Int {
    if (isEmpty()) return 0
    val markerLength = when {
        this[0] in BULLET_GLYPHS -> 1
        else -> 0
    }
    if (markerLength == 0) return 0
    var end = markerLength
    while (end < length && this[end] == ' ') end += 1
    return end
}

private enum class LineJoin { SPACED, WRAP, COMPOUND, URL, TIGHT }

private val compoundPattern = Regex("""[\p{L}\p{N}]+(?:[-‐][\p{L}\p{N}]+)+""")

private class ReflowLineJoins(lines: List<SharedPdfReflowTextLine>) {
    // PDFium uses the same cue for both kinds of hyphen. Use intact spellings on
    // this page, including those appearing later or across differently styled spans.
    private val compounds by lazy(LazyThreadSafetyMode.NONE) {
        buildSet {
            for (line in lines) {
                for (match in compoundPattern.findAll(line.text)) {
                    add(match.value.replace('‐', '-').lowercase())
                }
            }
        }
    }

    fun between(previous: String, next: String, urlContinues: Boolean): LineJoin {
        val last = previous.lastOrNull() ?: return LineJoin.SPACED
        val first = next.firstOrNull() ?: return LineJoin.SPACED
        if (last.isWhitespace() || first.isWhitespace()) return LineJoin.TIGHT
        // Only join inside the current block, at a URL delimiter. An ordinary
        // slash or the end of a complete link still needs a word separator.
        if ((last in "/?#&=‐-\u00AD" || first in "/?#&") && (urlContinues || endsWithUrl(previous))) {
            return LineJoin.URL
        }
        if (last in "-‐\u00AD" && first.isLetterOrDigit()) {
            val left = previous.dropLast(1).takeLastWhile(::wordPart)
            val right = next.takeWhile(::wordPart)
            if (left.isEmpty()) return LineJoin.SPACED
            val candidate = "$left-$right".replace('‐', '-').lowercase()
            if (candidate in compounds) return LineJoin.COMPOUND
            if (last != '\u00AD' && (right == "and" || right == "or")) return LineJoin.SPACED
            return LineJoin.WRAP
        }
        return if (last.isCjk() && first.isCjk()) LineJoin.TIGHT else LineJoin.SPACED
    }

    private fun endsWithUrl(line: String): Boolean {
        val token = line.takeLastWhile { !it.isWhitespace() }.trimStart('(', '[', '<', '"')
        return token.startsWith("https://", ignoreCase = true) ||
            token.startsWith("http://", ignoreCase = true) ||
            token.startsWith("www.", ignoreCase = true)
    }

    private fun wordPart(c: Char) = c.isLetterOrDigit() || c == '-' || c == '‐'

    private fun Char.isCjk(): Boolean = when (code) {
        in 0x2E80..0x2FDF, in 0x3040..0x30FF, in 0x3400..0x4DBF, in 0x4E00..0x9FFF,
        in 0xF900..0xFAFF, in 0xFF00..0xFFEF, in 0xAC00..0xD7AF -> true
        else -> false
    }
}

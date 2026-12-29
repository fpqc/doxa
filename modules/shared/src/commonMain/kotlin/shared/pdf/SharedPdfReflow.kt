package io.github.fpqc.doxa.shared.pdf

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Writer-side stamp for everything the Text View generator produces.
 *
 * Bump whenever extraction or emission changes *what a page becomes* — line grouping, paragraph
 * joining, heading levels, markup — so a reading written by an older generator is regenerated instead
 * of served stale (see [isSharedPdfReflowStale]). A purely cosmetic stylesheet change that keeps the
 * same DOM does not need a bump.
 */
const val SHARED_PDF_REFLOW_FORMAT_VERSION: Int = 6

/** `<meta>` that carries [SHARED_PDF_REFLOW_FORMAT_VERSION] into the imported chapter head. */
const val SHARED_PDF_REFLOW_VERSION_META_NAME: String = "reader-reflow-version"

/**
 * True when a generated document predates [currentVersion].
 *
 * A missing stamp means the file was written before versioning existed, which is stale by definition.
 * The importer keeps only a bounded prefix of the source head (`MAX_HTML_HEAD_SCAN_CHARS`), and the
 * header emits this stamp first inside `<head>`, so a truncated prefix still carries it.
 */
fun isSharedPdfReflowStale(
    documentHtml: String,
    currentVersion: Int = SHARED_PDF_REFLOW_FORMAT_VERSION
): Boolean {
    val pattern = "<meta\\s+name=\"${Regex.escape(SHARED_PDF_REFLOW_VERSION_META_NAME)}\"\\s+content=\"(\\d+)\""
    val stamp = Regex(pattern, RegexOption.IGNORE_CASE)
        .find(documentHtml)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()
    return stamp == null || stamp < currentVersion
}

/**
 * Android JNI stores PDFium boxes as [left, bottom, right, top] with Y increasing upwards.
 * Normalize either vertical ordering before grouping glyphs by the highest ink on the line.
 */
class SharedPdfReflowCharBox(values: FloatArray?, index: Int) {
    private val offset = index * 4
    private val hasValues = values != null && offset >= 0 && offset + 3 < values.size

    /** Left pen edge, or NaN when the platform had no box for this character. */
    val left: Float = if (hasValues) values!![offset] else Float.NaN

    /** Right pen edge, or NaN. */
    val right: Float = if (hasValues) values!![offset + 2] else Float.NaN

    /** Box bottom, in smallest-lower-left page space. NaN when there was no box. */
    val bottom: Float = when {
        !hasValues -> Float.NaN
        else -> {
            val first = values!![offset + 1]
            val second = values!![offset + 3]
            when {
                first.isFinite() && second.isFinite() -> minOf(first, second)
                first.isFinite() -> first
                second.isFinite() -> second
                else -> Float.NaN
            }
        }
    }

    /**
     * Box top, in smallest-lower-left page space.
     *
     * This is the *line* key, not the glyph's ink bottom. pdfium's char box hugs the glyph's ink, so a
     * descender (`p`, `g`, `y`, a comma) sits up to ~0.4 em below the baseline that an `x`-height letter
     * shares, and grouping on the ink bottom split every word containing one onto its own line. The top
     * edge is flat across a visual line for a given font size, which is what grouping actually needs.
     */
    val top: Float = when {
        !hasValues -> Float.NaN
        else -> {
            val first = values!![offset + 1]
            val second = values!![offset + 3]
            when {
                first.isFinite() && second.isFinite() -> maxOf(first, second)
                first.isFinite() -> first
                second.isFinite() -> second
                else -> Float.NaN
            }
        }
    }

    /** A box that can position a glyph: finite values and a live area. */
    val isValid: Boolean
        get() = left.isFinite() && right.isFinite() && top.isFinite() && right != left

    private fun Float.isFinite(): Boolean = !isNaN() && this != Float.POSITIVE_INFINITY && this != Float.NEGATIVE_INFINITY
}

/**
 * Box lookup for one page, so a caller cannot mix index spaces between text and style.
 *
 * Position by index, never consume in order: the caller's index is the pdfium character index, which is
 * the same index its sizes, weights and flags use.
 */
fun sharedPdfReflowCharBoxes(values: FloatArray?): (Int) -> SharedPdfReflowCharBox = { index ->
    SharedPdfReflowCharBox(values, index)
}

data class SharedPdfReflowTextSpan(
    val text: String,
    val size: Float,
    val isBold: Boolean,
    val isItalic: Boolean,
    /** Set when this span is a raised footnote reference and must be set as one (see [SharedPdfReflowSpanCue]). */
    val cue: SharedPdfReflowSpanCue? = null
)

/**
 * A raised footnote reference: a short label ("1", "12", "a") set small and above its line.
 *
 * [label] identifies the note it points at: the note's own marker at the foot of the page carries the same
 * label, so the reference can link to it when that note is on the same page.
 */
data class SharedPdfReflowSpanCue(
    val label: String
)

sealed interface SharedPdfReflowPageElement {
    /**
     * Reading-order key in smallest-lower-left page space: a text line's baseline or an image's top.
     * Smaller is higher on the page. Compared through [sharedPdfReflowElementOrder], never with `>=`.
     */
    val orderY: Float
}

data class SharedPdfReflowTextElement(
    val line: SharedPdfReflowTextLine,
    override val orderY: Float = line.baselineY
) : SharedPdfReflowPageElement

data class SharedPdfReflowImageElement(
    val base64Data: String,
    val width: Int,
    val height: Int,
    /** Top edge in smallest-lower-left page space, so it sorts against a baseline like for like. */
    override val orderY: Float,
    val mimeType: String = "image/jpeg"
) : SharedPdfReflowPageElement

data class SharedPdfReflowTextLine(
    val spans: List<SharedPdfReflowTextSpan>,
    /** Baseline in smallest-lower-left page space. See [SharedPdfReflowCharBox]. */
    val baselineY: Float,
    val charCount: Int,
    /**
     * First glyph's left edge and last glyph's right edge, in smallest-lower-left page space. NaN when
     * the caller had no boxes; the paragraph rules then fall back to one paragraph per line.
     */
    val startX: Float = Float.NaN,
    val endX: Float = Float.NaN
) {
    val text: String = spans.joinToString("") { it.text }
    val hasGeometry: Boolean get() = !startX.isNaN() && !endX.isNaN()
    val maxSize: Float get() = spans.filter { it.text.isNotBlank() }.maxOfOrNull { it.size } ?: 0f
}

data class SharedPdfReflowPage(
    val pageNumber: Int,
    val elements: List<SharedPdfReflowPageElement>
)

/**
 * Vertical drift that still means "same line", as a fraction of the font size.
 *
 * Grouping compares the line's tallest glyph top (see [buildReaderReflowTextLines]), which is flat across
 * a visual line. A real wrapped line moves by at least one line pitch, ~1.2 em, so anything under half an
 * em can only be intra-line jitter.
 */
private const val LINE_DRIFT_TOLERANCE_EM = 0.5f

/** A glyph may start slightly left of where the pen was (kerning, a script variant) on the same line. */
private const val PEN_TOLERANCE_EM = 0.5f

/**
 * A gap between two glyphs this wide (in em) ends a table cell.
 *
 * Measured on real pages: the gaps inside a table row run 9.4–9.7 em, while every other line of nine
 * pages — justified prose whose spaces are stretched, a list marker's separator, footnotes, headings —
 * stays under 1.3 em. The threshold sits between the two with more than an em of room on either side.
 */
private const val TABLE_CELL_GAP_EM = 2f

/**
 * Groups one page's characters into visual lines.
 *
 * pdfium does not put a `\n` at the end of a wrapped line, so without geometry a soft-wrapped
 * paragraph arrives as one run and every later heuristic misreads it. A wrapped character therefore
 * also starts a line when its glyph top drifts more than [LINE_DRIFT_TOLERANCE_EM] from the line's, or
 * the pen moves left more than [PEN_TOLERANCE_EM]. Hard `\r`/`\n` still force a break, and a character
 * without geometry ([isWrapped] false) keeps one line per hard break — the behaviour every caller had
 * before boxes were used.
 *
 * [glyphTopAt] must be the box top, and how this function uses it matters. pdfium's char box hugs the
 * glyph's ink, so no single glyph's top identifies a line: a space reports the *baseline* (`top` = the
 * `bottom` edge) while a cap or ascender reaches ~0.7 em above it. A line is therefore keyed on the
 * **maximum** top seen so far and only starts a new one when a glyph rises clearly above that key. The
 * stored [SharedPdfReflowTextLine.baselineY] is that key, which is why it is flat between lines of the
 * same size set and only needs to be consistent, not to be a real typographic baseline.
 *
 * The input is one entry per character, already normalised by the caller: [textAt] returns the text to
 * append, and the empty string means "skip this character" (junk, a zero code). `\r` and `\n` must be
 * returned as themselves so this function can break the line. Positions are ignored unless [isWrapped].
 */
fun buildReaderReflowTextLines(
    count: Int,
    textAt: (Int) -> String,
    sizeAt: (Int) -> Float,
    boldAt: (Int) -> Boolean,
    italicAt: (Int) -> Boolean,
    penXAt: (Int) -> Float,
    glyphTopAt: (Int) -> Float,
    isWrapped: Boolean,
    /**
     * Right edge of the glyph at this index: pdfium's box right, which is where the next glyph starts.
     *
     * Indices are the same ones every other `…At` parameter takes, including the characters
     * [textAt] returns "" for, so this must answer for the whole `0 until count` range.
     *
     * Only [isWrapped] callers that can supply it use it, and without it the page reads exactly as it
     * always did. It exists because pdfium gives a row of table cells as one line — the cells are glyphs
     * with a wide space between them, not separate runs — so a cell boundary has to be read off the glyph
     * boxes. Nothing else in a PDF leaves a gap anywhere near [TABLE_CELL_GAP_EM].
     */
    glyphRightAt: ((Int) -> Float)? = null,
    /**
     * The raised footnote reference at this character index, or null.
     *
     * A cue is set noticeably smaller than the text beside it and starts above its line, which is
     * otherwise exactly the signal for a tall glyph to start a new line. A cue therefore keeps the line
     * it follows, and its baseline is taken from that line rather than from its own (raised) ink, so a
     * line with several cues still groups as one.
     */
    spanCueAt: ((Int) -> SharedPdfReflowSpanCue?)? = null
): List<SharedPdfReflowTextLine> {
    val lines = mutableListOf<SharedPdfReflowTextLine>()
    val spans = mutableListOf<SharedPdfReflowTextSpan>()
    val buffer = StringBuilder()
    var spanSize = -1f
    var spanBold = false
    var spanItalic = false
    var spanCue: SharedPdfReflowSpanCue? = null
    var baseline = 0f
    var maxSize = 0f
    var startX = Float.NaN
    var endX = Float.NaN
    var lastPenX = 0f
    var lastGlyphRight = Float.NaN
    var hasGeometry = false

    fun commitSpan() {
        if (buffer.isEmpty()) return
        spans += SharedPdfReflowTextSpan(
            text = buffer.toString(),
            size = spanSize,
            isBold = spanBold,
            isItalic = spanItalic,
            cue = spanCue
        )
        buffer.clear()
    }

    fun commitLine() {
        commitSpan()
        if (spans.isNotEmpty()) {
            val text = spans.joinToString("") { it.text }
            if (text.isNotBlank()) {
                lines += SharedPdfReflowTextLine(
                    spans = spans.toList(),
                    baselineY = baseline,
                    charCount = text.length,
                    startX = startX,
                    endX = endX
                )
            }
            spans.clear()
        }
        baseline = 0f
        maxSize = 0f
        startX = Float.NaN
        endX = Float.NaN
        lastGlyphRight = Float.NaN
        hasGeometry = false
    }

    for (index in 0 until count) {
        val text = textAt(index)
        if (text.isEmpty()) continue
        if (text == "\r" || text == "\n") {
            commitLine()
            continue
        }
        val size = sizeAt(index).coerceAtLeast(0f)
        val penX = if (isWrapped) penXAt(index) else 0f
        val cue = if (isWrapped) spanCueAt?.invoke(index) else null
        val glyphTop = when {
            !isWrapped -> 0f
            // A raised reference keeps the line it follows rather than starting a line of its own.
            cue != null && buffer.isNotEmpty() -> baseline
            else -> glyphTopAt(index)
        }
        // Measured at the whitespace itself: a cell separator *is* a space, simply a very wide one, so
        // skipping whitespace here would throw away the only place the gap shows.
        val cellGap = if (isWrapped && glyphRightAt != null && buffer.isNotEmpty() && lastGlyphRight.isFinite()) {
            penX - lastGlyphRight
        } else {
            0f
        }
        if (isWrapped && buffer.isNotEmpty() &&
            (glyphTop - baseline > LINE_DRIFT_TOLERANCE_EM * maxOf(size, maxSize, 1f) ||
                penX < lastPenX - PEN_TOLERANCE_EM * maxOf(size, 1f) ||
                // A raised reference sits where it marks the word, often positioned on its own text run
                // after a gap; that gap is superscript placement, not a table cell boundary.
                (cue == null && cellGap > TABLE_CELL_GAP_EM * maxOf(size, 1f)))
        ) {
            // The buffer is committed too: a break that arrives mid-span otherwise carried the old
            // line's glyphs into the new one and left endX one glyph's left edge short of the edge.
            // A cell gap splits this way on purpose: each cell becomes its own line, which is what the
            // table detector reads as a row.
            commitLine()
        }

        val isBold = boldAt(index)
        val isItalic = italicAt(index)
        if (buffer.isEmpty()) {
            baseline = glyphTop
            maxSize = size
            hasGeometry = isWrapped
            startX = penX
        } else if (isWrapped) {
            // The line's key is its tallest glyph: a space reports the baseline, a cap or ascender
            // ~0.7 em above it, and only the maximum stays flat across a line set from one font.
            baseline = maxOf(baseline, glyphTop)
        }
        if (hasGeometry) endX = penX
        maxSize = maxOf(maxSize, size)
        lastPenX = penX
        lastGlyphRight = if (isWrapped && glyphRightAt != null) glyphRightAt(index) else Float.NaN

        if (buffer.isEmpty()) {
            spanSize = size
            spanBold = isBold
            spanItalic = isItalic
            spanCue = cue
            buffer.append(text)
        } else if (!text.all { it.isWhitespace() } &&
            (size != spanSize || isBold != spanBold || isItalic != spanItalic || cue != spanCue)
        ) {
            commitSpan()
            spanSize = size
            spanBold = isBold
            spanItalic = isItalic
            spanCue = cue
            buffer.append(text)
        } else {
            buffer.append(text)
        }
    }
    commitLine()
    return lines
}

/**
 * The legacy per-index contract, kept for a caller that has only text.
 *
 * [boxTopYAt] is **not** a top despite the name it shipped with: it is the caller's box element `1`,
 * which is a baseline on Android and desktop and a top-origin top on iOS. It is therefore never used for
 * geometry — [isWrapped] is false and every hard break is a line, as before — and any caller with boxes
 * should call the array overload with an explicit baseline instead.
 */
@Deprecated("Call the array overload with an explicit baseline so the box origin is not guessed.")
fun buildReaderReflowTextLines(
    rawText: String,
    charCount: Int,
    sizeAt: (Int) -> Float,
    weightAt: (Int) -> Int,
    flagsAt: (Int) -> Int,
    boxTopYAt: (Int) -> Float?,
): List<SharedPdfReflowTextLine> {
    val actualCount = minOf(charCount, rawText.length)
    fun textAt(index: Int): String {
        val character = rawText[index]
        return when {
            character.code == 0 -> ""
            character == '\r' || character == '\n' -> character.toString()
            isReflowJunkCode(character.code) -> ""
            character == '\u00A0' || character == '\u0009' -> " "
            character == '\u00AD' -> "-"
            else -> character.toString()
        }
    }
    return buildReaderReflowTextLines(
        count = actualCount,
        textAt = { index -> textAt(index) },
        sizeAt = { index -> sizeAt(index).coerceAtLeast(0f) },
        boldAt = { index -> weightAt(index) > 600 },
        italicAt = { index -> (flagsAt(index) and 64) != 0 },
        penXAt = { 0f },
        glyphTopAt = { index -> boxTopYAt(index) ?: 0f },
        isWrapped = false
    )
}

/**
 * Characters pdfium emits that are not text: unassigned, noncharacters, private-use, lone surrogates and
 * C1 controls. Public because each platform applies its own normalisation against the same list.
 */
fun isReflowJunkCode(code: Int): Boolean = when {
    code == 0xFFFE || code == 0xFFFF || code == 0xFFFD -> true
    code in 0xE000..0xF8FF -> true
    code in 0xD800..0xDFFF -> true
    code in 0x7F..0x9F -> true
    else -> false
}

/**
 * Reading order for a page's mixed text and image elements.
 *
 * Page space is smallest-lower-left, so a larger [SharedPdfReflowPageElement.orderY] is *higher* on the
 * page and reading order is descending. Ties break on `orderY` itself, then on horizontal position, so
 * two lines sharing a baseline keep left-to-right order and nothing depends on the order the platform
 * concatenated its list in — the old merge did, which is how an image could land above the text that
 * preceded it.
 */
fun sharedPdfReflowElementOrder(elements: List<SharedPdfReflowPageElement>): List<SharedPdfReflowPageElement> =
    elements.sortedWith(
        compareByDescending<SharedPdfReflowPageElement> { (it.orderY * 10f).roundToInt() }
            .thenByDescending { it.orderY }
            .thenBy { element ->
                when (element) {
                    is SharedPdfReflowTextElement -> element.line.startX.takeIf { !it.isNaN() } ?: 0f
                    // An image at the same y as a line sits above it: the line is the caption or the
                    // text that follows the figure.
                    is SharedPdfReflowImageElement -> Float.NEGATIVE_INFINITY
                }
            }
    )

// ---------------------------------------------------------------------------------------------------
// Images
// ---------------------------------------------------------------------------------------------------

/**
 * Longest side an inline image is stored at, in pixels; the other side keeps its proportion.
 *
 * A Text View is read on a phone, where the column is a few hundred points across and a 3x display
 * still tops out near this. Storing a scanned page's figure at its native resolution cost 332 KB of
 * base64 against 78 KB at 960, for pixels no screen shows — measured on a real 1600x1000 figure.
 */
const val REFLOW_IMAGE_MAX_PX = 960

/** JPEG quality the downscale is encoded at: below ~70 the artifacting shows in a photograph. */
const val REFLOW_IMAGE_JPEG_QUALITY = 78

/** An image at or under this many pixels a side is left exactly as it is: it is already a glyph or a rule. */
const val REFLOW_IMAGE_MIN_SIDE = 24

/**
 * How an extracted image should be stored, or null when it is too small to be worth anything.
 *
 * Pure pixels-in, pixels-out so every platform agrees and the rule can be tested without a decoder:
 * Android, iOS and desktop all extracted images for themselves and each had its own idea of what to
 * keep. [width] and [height] are the raster's own, which is what the reader has to reserve space for
 * regardless of how far the stored JPEG is scaled.
 */
fun sharedPdfReflowImagePlan(width: Int, height: Int): SharedPdfReflowImagePlan? {
    if (width < REFLOW_IMAGE_MIN_SIDE || height < REFLOW_IMAGE_MIN_SIDE) return null
    val widest = maxOf(width, height)
    if (widest <= REFLOW_IMAGE_MAX_PX) {
        return SharedPdfReflowImagePlan(width, height, quality = REFLOW_IMAGE_JPEG_QUALITY, ratio = 1f)
    }
    // Aspect ratio kept, and the long side set to the cap: a tall figure is capped by its height.
    val scale = REFLOW_IMAGE_MAX_PX.toFloat() / widest
    return SharedPdfReflowImagePlan(
        width = (width * scale).roundToInt().coerceAtLeast(1),
        height = (height * scale).roundToInt().coerceAtLeast(1),
        quality = REFLOW_IMAGE_JPEG_QUALITY,
        ratio = scale
    )
}

/** Size and encoding to store an extracted image at, and the size to reserve on the page for it. */
data class SharedPdfReflowImagePlan(
    /** Width to encode the JPEG at; the page still lays the image out at [layoutWidth]. */
    val width: Int,
    val height: Int,
    val quality: Int,
    /**
     * How far [width] and [height] are scaled from the raster's own size, 1 when it is stored whole.
     *
     * A caller that renders its own bitmap — iOS does — can render at the stored size directly instead
     * of rendering full size, scaling down, and throwing the extra pixels away.
     */
    val ratio: Float,
    /** Width the raster actually has, which the `<img>` reserves space from. */
    val layoutWidth: Int = layoutWidthOf(width, ratio),
    val layoutHeight: Int = layoutHeightOf(height, ratio)
)

/** The raster's own size, which [SharedPdfReflowImagePlan.ratio] was derived from. */
private fun layoutWidthOf(storedWidth: Int, ratio: Float): Int =
    if (ratio >= 1f || ratio <= 0f) storedWidth else (storedWidth / ratio).roundToInt()

private fun layoutHeightOf(storedHeight: Int, ratio: Float): Int =
    if (ratio >= 1f || ratio <= 0f) storedHeight else (storedHeight / ratio).roundToInt()

// ---------------------------------------------------------------------------------------------------
// Footnotes
// ---------------------------------------------------------------------------------------------------

/**
 * How far under the body size a run has to be set to be footnote type rather than emphasis.
 *
 * Notes are set about three quarters of the body size and their markers rather smaller still; 0.85
 * separates both from a body line in a slightly different size and from small caps or a caption.
 */
internal const val FOOTNOTE_CUE_SIZE_RATIO = 0.85f

/** Rough ascent of a glyph's ink above the baseline, in ems: what a top edge says about its baseline. */
internal const val ASCENDER_EM = 0.7f

/**
 * How far a small label's top has to stand above the line it would sit on, in ems of the body size, to be
 * a superscript rather than ordinary small type.
 *
 * A superscript is raised about a third of an em; 0.25 leaves room for a line whose tallest glyphs are
 * x-height letters (which move the line's top down by ~0.2 em) without taking an unraised small glyph for
 * a raised one.
 */
private const val SUPERSCRIPT_RISE_EM = 0.25f

/** Digits, or a short letter marker ("a", "iv"), that can label a note or a reference to one. */
private val FOOTNOTE_CUE_LABEL = Regex("""^(?:\d{1,3}|[A-Za-z]{1,2}|[ivxIVX]{1,4})$""")

/**
 * Label of the note this line opens, or null when the line is not a note.
 *
 * A note is small type that opens at the page's left text edge and sits below the body's last line, with
 * a small label in front of its text ("1  The first note"). A body line opening with a small label is
 * body-size itself, and every part of the test is needed to tell the two apart.
 */
internal fun noteMarkerLabel(
    line: SharedPdfReflowTextLine,
    baseSize: Float,
    bodyLeft: Float,
    lowestBodyBaseline: Float
): String? {
    if (!line.hasGeometry) return null
    if (lowestBodyBaseline.isFinite() && line.baselineY >= lowestBodyBaseline) return null
    if (line.startX - bodyLeft > maxOf(baseSize * 0.5f, 4f)) return null
    val marker = line.text.takeWhile { !it.isWhitespace() }
    if (marker.isEmpty() || !FOOTNOTE_CUE_LABEL.matches(marker)) return null
    val first = line.spans.firstOrNull { it.text.isNotBlank() } ?: return null
    if (!first.isSmallAgainst(baseSize)) return null
    val rest = line.dropLeadingChars(marker.length)
    if (!rest.text.isNotBlank() || rest.maxSize > baseSize * FOOTNOTE_CUE_SIZE_RATIO) return null
    return marker
}

private fun SharedPdfReflowTextSpan.isSmallAgainst(baseSize: Float): Boolean =
    size > 0f && size.isFinite() && size <= baseSize * FOOTNOTE_CUE_SIZE_RATIO

private fun Float.isFinite(): Boolean = !isNaN() && this != Float.POSITIVE_INFINITY && this != Float.NEGATIVE_INFINITY

/** The line without its first [count] characters, or null when that is all of it. */
internal fun SharedPdfReflowTextLine.dropLeadingChars(count: Int): SharedPdfReflowTextLine {
    var drop = count
    val kept = spans.mapNotNull { span ->
        if (drop >= span.text.length) {
            drop -= span.text.length
            null
        } else {
            span.copy(text = span.text.substring(drop).also { drop = 0 })
        }
    }
    return SharedPdfReflowTextLine(kept, baselineY, kept.sumOf { it.text.length }, startX, endX)
}

/**
 * A platform's characters for one page, so the shared emitter can build its lines again.
 *
 * Building lines needs the page's body size to tell a raised reference from a tall glyph, and only the
 * emitter knows which size carries the document (it samples the document or measures a page). So once it
 * has that size it asks the caller for the page again with that one fact.
 */
fun interface SharedPdfReflowLineSource {
    /** The page's elements with its footnote cues resolved, or null when its geometry cannot carry them. */
    fun linesFor(bodySize: Float): List<SharedPdfReflowPageElement>?
}

/**
 * Once the page's body size is known: the cue lookup every platform's line builder takes.
 *
 * Kept as one named call so the footnote policy is applied in exactly one place — Android, iOS and
 * desktop pass the same resolver and so cannot drift apart on it.
 */
fun sharedPdfReflowSpanCueResolver(
    count: Int,
    textAt: (Int) -> String,
    sizeAt: (Int) -> Float,
    topAt: (Int) -> Float,
    penXAt: (Int) -> Float,
    bodySize: Float
): (Int) -> SharedPdfReflowSpanCue? {
    // One pass over the page, done when the builder first asks, not one lookup per glyph.
    var detected: ((Int) -> SharedPdfReflowSpanCue?)? = null
    return { index ->
        val resolver = detected ?: sharedPdfReflowSpanCues(count, textAt, sizeAt, topAt, penXAt, bodySize)
            .also { detected = it }
        resolver(index)
    }
}

/**
 * Which glyphs of a page are raised footnote references.
 *
 * A reference is a short label set small (no more than [FOOTNOTE_CUE_SIZE_RATIO] of the body size) whose
 * ink starts above the tallest body glyph on its own line by more than [SUPERSCRIPT_RISE_EM]. It has to
 * have body text beside it on the same line: a small label alone at the foot of a page or in a margin is
 * not a reference inside a sentence.
 */
private fun sharedPdfReflowSpanCues(
    count: Int,
    textAt: (Int) -> String,
    sizeAt: (Int) -> Float,
    topAt: (Int) -> Float,
    penXAt: (Int) -> Float,
    bodySize: Float
): (Int) -> SharedPdfReflowSpanCue? {
    if (count <= 0 || bodySize <= 0f) return { null }
    val cueSize = bodySize * FOOTNOTE_CUE_SIZE_RATIO
    val cues = HashMap<Int, SharedPdfReflowSpanCue>()
    var index = 0
    while (index < count) {
        val label = labelAt(index, textAt, count, FOOTNOTE_CUE_LABEL)
        if (label == null) {
            index += 1
            continue
        }
        val labelEnd = index + label.length
        val labelIsSmall = (index until labelEnd).all { i ->
            val size = sizeAt(i)
            size.isFinite() && size > 0f && size <= cueSize
        }
        if (!labelIsSmall) {
            index += 1
            continue
        }
        if (isRaisedOverLine(index, labelEnd, count, textAt, sizeAt, topAt, penXAt, bodySize, cueSize)) {
            cues[index] = SharedPdfReflowSpanCue(label)
        }
        index = labelEnd
    }
    return { index -> cues[index] }
}

/** The label that is a whole token at [index], or null when nothing starts there. */
private fun labelAt(
    index: Int,
    textAt: (Int) -> String,
    count: Int,
    pattern: Regex
): String? {
    val first = textAt(index).firstOrNull() ?: return null
    if (!first.isLetterOrDigit()) return null
    // A label opens a token, except that a raised reference sits directly after the word it marks
    // ("source1"): a change from letters to digits is a boundary, but a digit inside a number is not.
    if (index > 0) {
        val previous = textAt(index - 1).firstOrNull()
        val insideWord = previous?.isLetterOrDigit() == true &&
            !(previous.isLetter() && first.isDigit())
        if (insideWord) return null
    }
    val run = StringBuilder()
    var cursor = index
    while (cursor < count && run.length <= 4) {
        val character = textAt(cursor).firstOrNull() ?: break
        if (!character.isLetterOrDigit()) break
        run.append(character)
        cursor += 1
    }
    if (run.length > 4) return null
    val label = run.toString()
    return label.takeIf { pattern.matches(it) }
}

/**
 * Whether the small run from [start] to [endExclusive] sits above the line it belongs to, which is what
 * makes it a reference.
 *
 * The line is the glyphs around the label whose pen keeps moving right: a wrapped line resets the pen to
 * the left margin, which is what ends the walk. The label is raised when its ink top starts more than
 * [SUPERSCRIPT_RISE_EM] above the ascent its own size would have on that line's baseline, which is read
 * from the tallest body-size glyph on the line. Without body text beside it, a small label is not part of
 * a sentence and stays ordinary small type.
 */
private fun isRaisedOverLine(
    start: Int,
    endExclusive: Int,
    count: Int,
    textAt: (Int) -> String,
    sizeAt: (Int) -> Float,
    topAt: (Int) -> Float,
    penXAt: (Int) -> Float,
    bodySize: Float,
    cueSize: Float
): Boolean {
    var lineStart = start
    while (lineStart > 0) {
        val previous = lineStart - 1
        val previousText = textAt(previous)
        if (previousText.isEmpty()) {
            lineStart = previous
            continue
        }
        if (previousText == "\r" || previousText == "\n") break
        val previousPen = penXAt(previous)
        val currentPen = penXAt(lineStart)
        if (!previousPen.isFinite() || !currentPen.isFinite()) break
        if (previousPen > currentPen + PEN_TOLERANCE_EM * maxOf(sizeAt(lineStart), 1f)) break
        val previousTop = topAt(previous)
        val currentTop = topAt(lineStart)
        if (previousTop.isFinite() && currentTop.isFinite() &&
            abs(previousTop - currentTop) > bodySize * 1.5f
        ) break
        lineStart = previous
    }
    var lineEnd = endExclusive
    while (lineEnd < count) {
        val nextText = textAt(lineEnd)
        if (nextText.isEmpty()) {
            lineEnd += 1
            continue
        }
        if (nextText == "\r" || nextText == "\n") break
        val previous = lineEnd - 1
        val previousPen = penXAt(previous)
        val nextPen = penXAt(lineEnd)
        if (!previousPen.isFinite() || !nextPen.isFinite()) break
        if (nextPen < previousPen - PEN_TOLERANCE_EM * maxOf(sizeAt(lineEnd), 1f)) break
        val previousTop = topAt(previous)
        val nextTop = topAt(lineEnd)
        if (previousTop.isFinite() && nextTop.isFinite() &&
            abs(previousTop - nextTop) > bodySize * 1.5f
        ) break
        lineEnd += 1
    }
    var bodyTop = Float.NEGATIVE_INFINITY
    var hasBody = false
    for (i in lineStart until lineEnd) {
        val text = textAt(i)
        if (text.isBlank()) continue
        if (text == "\r" || text == "\n") continue
        val size = sizeAt(i)
        if (!size.isFinite() || size <= cueSize) continue
        val top = topAt(i)
        if (!top.isFinite()) continue
        if (top > bodyTop) bodyTop = top
        hasBody = true
    }
    if (!hasBody) return false
    val markerSize = (start until endExclusive).map { sizeAt(it) }.filter { it.isFinite() }.maxOrNull() ?: return false
    val markerTop = (start until endExclusive).map { topAt(it) }.filter { it.isFinite() }.maxOrNull() ?: return false
    // The line's baseline from its tallest body ink, then the top a glyph of the marker's own size would
    // have sitting on that baseline: anything more than a small rise above that is a superscript.
    val baseline = bodyTop - ASCENDER_EM * bodySize
    val unraisedTop = baseline + ASCENDER_EM * markerSize
    return markerTop - unraisedTop > SUPERSCRIPT_RISE_EM * bodySize
}

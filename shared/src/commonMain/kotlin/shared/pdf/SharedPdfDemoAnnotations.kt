package io.github.fpqc.doxa.shared.pdf

import io.github.fpqc.doxa.shared.currentTimestamp

/**
 * Shared port of Android's DemoAnnotationGenerator (app DemoAnnotationGenerator.kt)
 * and demo_art.svg "Try Doxa!" artwork.
 *
 * Android exposes this behind BuildConfig.DEBUG toolbar actions (bug-report for
 * the hardcoded generator, brush for importing demo_art.svg). Both draw the same
 * single-stroke handwritten "Try Doxa!" with decorative dots + underline.
 * iOS debug builds reuse this generator so the artwork matches Android exactly
 * (same 800-unit coordinate space, same centering, same colors/widths).
 */
object SharedPdfDemoAnnotations {
    private const val SVG_WIDTH = 800f
    private const val TARGET_WIDTH_PERCENT = 0.8f
    private const val START_Y = 0.2f

    private data class Dot(val cx: Float, val cy: Float, val r: Float, val argb: Int)

    // Android Color(...).copy(alpha=...) baked to ARGB (alpha*255 rounded).
    private val decorativeDots = listOf(
        Dot(120f, 90f, 5f, argbWithAlpha(0xF59E0B, 0.7f)),
        Dot(680f, 210f, 6f, argbWithAlpha(0xEC4899, 0.7f)),
        Dot(700f, 110f, 4f, argbWithAlpha(0x8B5CF6, 0.7f)),
        Dot(150f, 230f, 5f, argbWithAlpha(0x10B981, 0.6f)),
        Dot(650f, 80f, 4f, argbWithAlpha(0xF59E0B, 0.6f)),
        Dot(90f, 180f, 3f, argbWithAlpha(0xEC4899, 0.5f)),
        Dot(720f, 170f, 5f, argbWithAlpha(0x8B5CF6, 0.6f)),
    )

    // Same stroke data as Android DemoAnnotationGenerator.TEXT_STROKES_DATA ("Try Doxa!").
    private val textStrokesData = listOf(
        "M 80 115 L 140 115 M 110 115 L 110 175 Q 110 185 115 185",
        "M 150 145 L 150 180 M 150 155 Q 155 145 165 145 Q 172 145 175 150",
        "M 182 148 Q 188 165 195 175 M 208 148 Q 200 165 195 175 L 192 195 Q 188 215 175 212 Q 165 208 172 198",
        "M 260 112 L 260 182 M 260 112 Q 335 100 335 148 Q 335 192 260 182",
        "M 367 143 Q 343 144 345 165 Q 347 190 370 184 Q 393 181 391 161 Q 390 141 367 143",
        "M 410 145 L 449 184 M 449 145 L 409 184",
        "M 515 148 Q 478 132 474 163 Q 471 191 497 182 Q 516 174 515 148 M 515 146 L 515 181 Q 518 189 527 179",
        "M 556 114 L 552 164 M 552 180 L 552 184",
    )

    private const val UNDERLINE_DATA = "M 180 200 Q 400 220 620 200"

    private const val TEXT_COLOR_ARGB = 0xFF418377.toInt()
    private const val UNDERLINE_COLOR_ARGB = 0x99EC4899.toInt()
    private const val TEXT_STROKE_WIDTH = 0.004f
    private const val UNDERLINE_STROKE_WIDTH = 0.005f

    fun generate(
        pageIndex: Int,
        baseTimestamp: Long = currentTimestamp(),
        idPrefix: String = "demo_try_episteme",
    ): List<SharedPdfAnnotation> {
        val annotations = mutableListOf<SharedPdfAnnotation>()
        val scale = TARGET_WIDTH_PERCENT / SVG_WIDTH
        val startX = (1f - TARGET_WIDTH_PERCENT) / 2f
        var clock = baseTimestamp
        var strokeIndex = 0

        fun nextId(): String = "${idPrefix}_${pageIndex}_${strokeIndex++}_${clock}"

        fun toPdf(x: Float, y: Float, timestamp: Long): PdfPagePoint {
            val pdfX = startX + (x * scale)
            val pdfY = START_Y + (y * scale)
            return PdfPagePoint(pdfX, pdfY, timestamp)
        }

        decorativeDots.forEach { dot ->
            val center = toPdf(dot.cx, dot.cy, clock)
            val points = listOf(
                center,
                center.copy(x = center.x + 0.0001f, timestamp = clock + 10),
            )
            val relativeThickness = (dot.r / SVG_WIDTH) * 2.5f
            annotations.add(
                SharedPdfAnnotation(
                    id = nextId(),
                    pageIndex = pageIndex,
                    kind = PdfAnnotationKind.INK,
                    tool = PdfInkTool.PEN,
                    points = points,
                    colorArgb = dot.argb,
                    strokeWidth = relativeThickness,
                    createdAt = clock,
                ),
            )
            clock += 50
        }

        textStrokesData.forEach { raw ->
            // Android splits by 'M' so the pen lifts instead of connecting letters.
            parseSvgPathStrokes(raw).forEach { stroke ->
                if (stroke.isEmpty()) return@forEach
                val pdfPoints = stroke.map { p ->
                    clock += 8
                    toPdf(p.x, p.y, clock)
                }
                if (pdfPoints.isNotEmpty()) {
                    annotations.add(
                        SharedPdfAnnotation(
                            id = nextId(),
                            pageIndex = pageIndex,
                            kind = PdfAnnotationKind.INK,
                            tool = PdfInkTool.FOUNTAIN_PEN,
                            points = pdfPoints,
                            colorArgb = TEXT_COLOR_ARGB,
                            strokeWidth = TEXT_STROKE_WIDTH,
                            createdAt = clock,
                        ),
                    )
                    clock += 150
                }
            }
        }

        parseSvgPathStrokes(UNDERLINE_DATA).forEach { stroke ->
            if (stroke.isEmpty()) return@forEach
            val pdfPoints = stroke.map { p ->
                clock += 5
                toPdf(p.x, p.y, clock)
            }
            annotations.add(
                SharedPdfAnnotation(
                    id = nextId(),
                    pageIndex = pageIndex,
                    kind = PdfAnnotationKind.INK,
                    tool = PdfInkTool.PEN,
                    points = pdfPoints,
                    colorArgb = UNDERLINE_COLOR_ARGB,
                    strokeWidth = UNDERLINE_STROKE_WIDTH,
                    createdAt = clock,
                ),
            )
        }

        return annotations
    }

    internal data class SvgPoint(val x: Float, val y: Float)

    /**
     * Minimal SVG path parser for the demo data (M/L/Q, absolute + relative).
     * Returns one point list per pen-down stroke; M starts a new stroke.
     */
    internal fun parseSvgPathStrokes(pathData: String): List<List<SvgPoint>> {
        val tokens = tokenizePathData(pathData)
        if (tokens.isEmpty()) return emptyList()
        val strokes = mutableListOf<MutableList<SvgPoint>>()
        var current = mutableListOf<SvgPoint>()
        var cx = 0f
        var cy = 0f
        var i = 0
        var cmd = 'M'

        fun flush() {
            if (current.size >= 2 || (current.size == 1)) {
                // Keep single-point strokes (dots like i-dots); the caller
                // already filters empties. Android flatten keeps them too.
                strokes.add(current)
            }
            current = mutableListOf()
        }

        while (i < tokens.size) {
            val token = tokens[i]
            if (token.length == 1 && token[0].isLetter()) {
                cmd = token[0]
                i++
                if (cmd == 'M' || cmd == 'm') {
                    if (current.isNotEmpty()) flush()
                }
                continue
            }
            when (cmd) {
                'M', 'm' -> {
                    if (i + 1 >= tokens.size) break
                    val x = tokens[i].toFloatOrNull() ?: break
                    val y = tokens[i + 1].toFloatOrNull() ?: break
                    i += 2
                    if (cmd == 'm') {
                        cx += x
                        cy += y
                    } else {
                        cx = x
                        cy = y
                    }
                    if (current.isNotEmpty()) flush()
                    current.add(SvgPoint(cx, cy))
                    // Implicit lineto pairs after moveto.
                    cmd = if (cmd == 'm') 'l' else 'L'
                }
                'L', 'l' -> {
                    if (i + 1 >= tokens.size) break
                    val x = tokens[i].toFloatOrNull() ?: break
                    val y = tokens[i + 1].toFloatOrNull() ?: break
                    i += 2
                    if (cmd == 'l') {
                        cx += x
                        cy += y
                    } else {
                        cx = x
                        cy = y
                    }
                    current.add(SvgPoint(cx, cy))
                }
                'Q', 'q' -> {
                    if (i + 3 >= tokens.size) break
                    val c1x = tokens[i].toFloatOrNull() ?: break
                    val c1y = tokens[i + 1].toFloatOrNull() ?: break
                    val ex = tokens[i + 2].toFloatOrNull() ?: break
                    val ey = tokens[i + 3].toFloatOrNull() ?: break
                    i += 4
                    val absC1x = if (cmd == 'q') cx + c1x else c1x
                    val absC1y = if (cmd == 'q') cy + c1y else c1y
                    val absEx = if (cmd == 'q') cx + ex else ex
                    val absEy = if (cmd == 'q') cy + ey else ey
                    // Sample quadratic bezier (matches Path.approximate density roughly).
                    val steps = 16
                    for (s in 1..steps) {
                        val t = s.toFloat() / steps
                        val mt = 1f - t
                        val bx = mt * mt * cx + 2f * mt * t * absC1x + t * t * absEx
                        val by = mt * mt * cy + 2f * mt * t * absC1y + t * t * absEy
                        current.add(SvgPoint(bx, by))
                    }
                    cx = absEx
                    cy = absEy
                }
                else -> {
                    // Unsupported command for demo data; skip its coords.
                    i++
                }
            }
            // A new M token starts a new stroke; handled at top of loop,
            // but consecutive movetos without explicit command also split.
            if (i < tokens.size && tokens[i].length == 1 && tokens[i][0] == 'M') {
                if (current.isNotEmpty()) flush()
            }
        }
        if (current.isNotEmpty()) strokes.add(current)
        return strokes.filter { it.isNotEmpty() }
    }

    private fun tokenizePathData(pathData: String): List<String> {
        val normalized = pathData.replace(",", " ")
        val tokens = mutableListOf<String>()
        var current = StringBuilder()
        fun flushNumber() {
            if (current.isNotEmpty()) {
                tokens.add(current.toString())
                current = StringBuilder()
            }
        }
        var idx = 0
        while (idx < normalized.length) {
            val c = normalized[idx]
            when {
                c.isLetter() -> {
                    flushNumber()
                    tokens.add(c.toString())
                    idx++
                }
                c.isDigit() || c == '.' || c == '-' || c == '+' -> {
                    // Handle minus as separator (e.g. "185-5" is rare here but cheap).
                    if ((c == '-' || c == '+') && current.isNotEmpty()) {
                        flushNumber()
                    }
                    current.append(c)
                    idx++
                }
                c.isWhitespace() -> {
                    flushNumber()
                    idx++
                }
                else -> {
                    flushNumber()
                    idx++
                }
            }
        }
        flushNumber()
        return tokens
    }

    private fun argbWithAlpha(rgb: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (a shl 24) or (rgb and 0x00FFFFFF)
    }
}

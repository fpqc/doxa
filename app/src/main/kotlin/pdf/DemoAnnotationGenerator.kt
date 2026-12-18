/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.pdf

import android.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.PathParser
import io.github.fpqc.doxa.pdf.data.PdfAnnotation

object DemoAnnotationGenerator {

    private const val SVG_WIDTH = 800f

    private val DECORATIVE_DOTS = listOf(
        DotData(120f, 90f, 5f, Color(0xFFF59E0B), 0.7f),
        DotData(680f, 210f, 6f, Color(0xFFEC4899), 0.7f),
        DotData(700f, 110f, 4f, Color(0xFF8B5CF6), 0.7f),
        DotData(150f, 230f, 5f, Color(0xFF10B981), 0.6f),
        DotData(650f, 80f, 4f, Color(0xFFF59E0B), 0.6f),
        DotData(90f, 180f, 3f, Color(0xFFEC4899), 0.5f),
        DotData(720f, 170f, 5f, Color(0xFF8B5CF6), 0.6f)
    )

    private val TEXT_STROKES_DATA = listOf(
        // T
        "M 80 115 L 140 115 M 110 115 L 110 175 Q 110 185 115 185",
        // r
        "M 150 145 L 150 180 M 150 155 Q 155 145 165 145 Q 172 145 175 150",
        // y (Improvised: Smoother curves and proper descender loop)
        "M 182 148 Q 188 165 195 175 M 208 148 Q 200 165 195 175 L 192 195 Q 188 215 175 212 Q 165 208 172 198",
        "M 260 112 L 260 182 M 260 112 Q 335 100 335 148 Q 335 192 260 182",
        "M 367 143 Q 343 144 345 165 Q 347 190 370 184 Q 393 181 391 161 Q 390 141 367 143",
        "M 410 145 L 449 184 M 449 145 L 409 184",
        "M 515 148 Q 478 132 474 163 Q 471 191 497 182 Q 516 174 515 148 M 515 146 L 515 181 Q 518 189 527 179",
        "M 556 114 L 552 164 M 552 180 L 552 184",
    )

    private const val UNDERLINE_DATA = "M 180 200 Q 400 220 620 200"

    fun generateDemoAnnotations(pageIndex: Int): List<PdfAnnotation> {
        val annotations = mutableListOf<PdfAnnotation>()

        val targetWidthPercent = 0.8f

        val scaleX = targetWidthPercent / SVG_WIDTH

        // Center offsets (0.5 is middle of page)
        val startX = (1f - targetWidthPercent) / 2f
        val startY = 0.2f

        var currentTime = System.currentTimeMillis()

        fun transformPoint(x: Float, y: Float): PdfPoint {
            val pdfX = startX + (x * scaleX)
            val pdfY = startY + (y * scaleX)
            return PdfPoint(pdfX, pdfY, currentTime)
        }

        DECORATIVE_DOTS.forEach { dot ->
            val pdfPoint = transformPoint(dot.cx, dot.cy)

            val points = listOf(
                pdfPoint,
                pdfPoint.copy(x = pdfPoint.x + 0.0001f, timestamp = currentTime + 10)
            )

            val relativeThickness = (dot.r / SVG_WIDTH) * 2.5f

            annotations.add(
                PdfAnnotation(
                    type = AnnotationType.INK,
                    inkType = InkType.PEN,
                    pageIndex = pageIndex,
                    points = points,
                    color = dot.color.copy(alpha = dot.alpha),
                    strokeWidth = relativeThickness
                )
            )
            currentTime += 50
        }

        val textPaths = splitSvgPaths(TEXT_STROKES_DATA)
        textPaths.forEach { pathString ->
            val path = PathParser.createPathFromPathData(pathString)
            val flattenedPoints = flattenPath(path)

            if (flattenedPoints.isNotEmpty()) {
                val pdfPoints = flattenedPoints.mapIndexed { _, p ->
                    currentTime += 8
                    transformPoint(p.x, p.y).copy(timestamp = currentTime)
                }

                annotations.add(
                    PdfAnnotation(
                        type = AnnotationType.INK,
                        inkType = InkType.FOUNTAIN_PEN,
                        pageIndex = pageIndex,
                        points = pdfPoints,
                        color = Color(0xFF418377),
                        strokeWidth = 0.004f
                    )
                )
                currentTime += 150
            }
        }

        val underlinePath = PathParser.createPathFromPathData(UNDERLINE_DATA)
        val underlinePointsRaw = flattenPath(underlinePath)
        val underlinePdfPoints = underlinePointsRaw.map { p ->
            currentTime += 5
            transformPoint(p.x, p.y).copy(timestamp = currentTime)
        }

        annotations.add(
            PdfAnnotation(
                type = AnnotationType.INK,
                inkType = InkType.PEN,
                pageIndex = pageIndex,
                points = underlinePdfPoints,
                color = Color(0xFFEC4899).copy(alpha = 0.6f),
                strokeWidth = 0.005f
            )
        )

        return annotations
    }

    private data class DotData(val cx: Float, val cy: Float, val r: Float, val color: Color, val alpha: Float)
    private data class PointF(val x: Float, val y: Float)

    /**
     * Android's Path doesn't give us points directly. We use approximate().
     */
    private fun flattenPath(path: Path): List<PointF> {
        val approximation = path.approximate(0.5f)
        val points = mutableListOf<PointF>()

        var i = 0
        while (i < approximation.size) {
            val x = approximation[i + 1]
            val y = approximation[i + 2]
            points.add(PointF(x, y))
            i += 3
        }
        return points
    }

    /**
     * The SVG string might contain separate letters, but even within a letter
     * (like 'i' or 't') there might be a Move (M) command.
     * We must split by 'M' to ensure we don't draw connecting lines where the pen should lift.
     */
    private fun splitSvgPaths(@Suppress("SameParameterValue") rawPaths: List<String>): List<String> {
        val result = mutableListOf<String>()

        rawPaths.forEach { fullPathString ->
            val cleanStr = fullPathString.trim()

            val parts = cleanStr.split("M")

            parts.forEach { part ->
                if (part.isNotBlank()) {
                    result.add("M ${part.trim()}")
                }
            }
        }
        return result
    }
}
package io.github.fpqc.doxa.shared.ui

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.text.style.BaselineShift
import io.github.fpqc.doxa.paginatedreader.BlockStyle

/** Paint the CSS background, borders and corner radii for Android book blocks. */
fun Modifier.sharedNativeCssBox(blockStyle: BlockStyle): Modifier = drawBehind {
    val borderTop = blockStyle.borderTop
    val borderRight = blockStyle.borderRight
    val borderBottom = blockStyle.borderBottom
    val borderLeft = blockStyle.borderLeft
    val topWidth = borderTop?.width?.toPx() ?: 0f
    val rightWidth = borderRight?.width?.toPx() ?: 0f
    val bottomWidth = borderBottom?.width?.toPx() ?: 0f
    val leftWidth = borderLeft?.width?.toPx() ?: 0f

    val topLeftRadius = blockStyle.borderTopLeftRadius.toPx()
    val topRightRadius = blockStyle.borderTopRightRadius.toPx()
    val bottomRightRadius = blockStyle.borderBottomRightRadius.toPx()
    val bottomLeftRadius = blockStyle.borderBottomLeftRadius.toPx()

    if (blockStyle.backgroundColor.isSpecified && blockStyle.backgroundColor != Color.Transparent) {
        val backgroundPath = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = size.toRect(),
                    topLeft = CornerRadius(topLeftRadius, topLeftRadius),
                    topRight = CornerRadius(topRightRadius, topRightRadius),
                    bottomRight = CornerRadius(bottomRightRadius, bottomRightRadius),
                    bottomLeft = CornerRadius(bottomLeftRadius, bottomLeftRadius)
                )
            )
        }
        drawPath(backgroundPath, color = blockStyle.backgroundColor, style = Fill)
    }

    fun pathEffect(style: String?, width: Float): PathEffect? {
        return when (style) {
            "dashed" -> PathEffect.dashPathEffect(floatArrayOf(width * 3f, width * 2f), 0f)
            "dotted" -> PathEffect.dashPathEffect(floatArrayOf(width, width), 0f)
            else -> null
        }
    }

    if (topWidth > 0f && borderTop != null) {
        drawLine(
            color = borderTop.color,
            start = Offset(if (topLeftRadius > 0f) topLeftRadius else 0f, topWidth / 2f),
            end = Offset(if (topRightRadius > 0f) size.width - topRightRadius else size.width, topWidth / 2f),
            strokeWidth = topWidth,
            pathEffect = pathEffect(borderTop.style, topWidth)
        )
    }

    if (bottomWidth > 0f && borderBottom != null) {
        val y = size.height - (bottomWidth / 2f)
        drawLine(
            color = borderBottom.color,
            start = Offset(if (bottomLeftRadius > 0f) bottomLeftRadius else 0f, y),
            end = Offset(if (bottomRightRadius > 0f) size.width - bottomRightRadius else size.width, y),
            strokeWidth = bottomWidth,
            pathEffect = pathEffect(borderBottom.style, bottomWidth)
        )
    }

    if (leftWidth > 0f && borderLeft != null) {
        drawLine(
            color = borderLeft.color,
            start = Offset(leftWidth / 2f, if (topLeftRadius > 0f) topLeftRadius else 0f),
            end = Offset(leftWidth / 2f, if (bottomLeftRadius > 0f) size.height - bottomLeftRadius else size.height),
            strokeWidth = leftWidth,
            pathEffect = pathEffect(borderLeft.style, leftWidth)
        )
    }

    if (rightWidth > 0f && borderRight != null) {
        val x = size.width - (rightWidth / 2f)
        drawLine(
            color = borderRight.color,
            start = Offset(x, if (topRightRadius > 0f) topRightRadius else 0f),
            end = Offset(x, if (bottomRightRadius > 0f) size.height - bottomRightRadius else size.height),
            strokeWidth = rightWidth,
            pathEffect = pathEffect(borderRight.style, rightWidth)
        )
    }

    if (topLeftRadius > 0f && topWidth > 0f && leftWidth > 0f && borderTop != null) {
        drawArc(
            color = borderTop.color,
            startAngle = 180f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(leftWidth / 2f, topWidth / 2f),
            size = Size(topLeftRadius * 2 - leftWidth, topLeftRadius * 2 - topWidth),
            style = Stroke(width = topWidth)
        )
    }

    if (topRightRadius > 0f && topWidth > 0f && rightWidth > 0f && borderTop != null) {
        drawArc(
            color = borderTop.color,
            startAngle = 270f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(size.width - (topRightRadius * 2) + (rightWidth / 2f), topWidth / 2f),
            size = Size(topRightRadius * 2 - rightWidth, topRightRadius * 2 - topWidth),
            style = Stroke(width = topWidth)
        )
    }

    if (bottomRightRadius > 0f && bottomWidth > 0f && rightWidth > 0f && borderBottom != null) {
        drawArc(
            color = borderBottom.color,
            startAngle = 0f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(
                size.width - (bottomRightRadius * 2) + (rightWidth / 2f),
                size.height - (bottomRightRadius * 2) + (bottomWidth / 2f)
            ),
            size = Size(bottomRightRadius * 2 - rightWidth, bottomRightRadius * 2 - bottomWidth),
            style = Stroke(width = bottomWidth)
        )
    }

    if (bottomLeftRadius > 0f && bottomWidth > 0f && leftWidth > 0f && borderBottom != null) {
        drawArc(
            color = borderBottom.color,
            startAngle = 90f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(leftWidth / 2f, size.height - (bottomLeftRadius * 2) + (bottomWidth / 2f)),
            size = Size(bottomLeftRadius * 2 - leftWidth, bottomLeftRadius * 2 - bottomWidth),
            style = Stroke(width = bottomWidth)
        )
    }
}

/**
 * The raise/lower an inline run needs, from `<sub>`/`<sup>` or from CSS
 * `vertical-align`.
 *
 * Callers pass the em ratio [verticalAlignEm] rather than the raw declaration:
 * the two units are not interchangeable (see [sharedNativeVerticalAlignEm]).
 */
internal fun sharedNativeBaselineShift(tag: String?, verticalAlignEm: Float?): BaselineShift? {
    return when (tag?.lowercase()) {
        "sub", "subscript" -> BaselineShift.Subscript
        "sup", "super", "superscript" -> BaselineShift.Superscript
        else -> verticalAlignEm?.let(::sharedNativeLengthBaselineShift)
    }
}

/**
 * Raise given as raw CSS `vertical-align`, for callers that still hold the text.
 */
internal fun sharedNativeBaselineShift(tag: String?, verticalAlign: String?): BaselineShift? =
    sharedNativeBaselineShift(tag, verticalAlign?.let(::sharedNativeVerticalAlignEm))

/**
 * CSS `vertical-align` length reduced to ems of the run's own font size.
 *
 * The two units both *look* like ems but are not: CSS measures the length
 * against the *line box*, Compose's [BaselineShift] against the run's own
 * ascent, and the difference is what a drop cap is made of. `.dropcap {
 * font-size: 2em; vertical-align: -0.12em }` — a sink of a tenth of a line,
 * which is how drop caps are authored — asks for that glyph to hang from the
 * baseline by about half its own height; taking -0.12 at face value moved it by
 * a sliver, invisible next to a cap the size of a line.
 */
internal fun sharedNativeVerticalAlignEm(value: String): Float? {
    val trimmed = value.trim().lowercase()
    return when {
        trimmed.endsWith("rem") -> trimmed.removeSuffix("rem").toFloatOrNull()?.times(SHARED_REM_TO_EM)
        trimmed.endsWith("em") -> trimmed.removeSuffix("em").toFloatOrNull()
        trimmed.endsWith("%") -> trimmed.removeSuffix("%").toFloatOrNull()?.div(100f)
        // Any other keyword (baseline, middle, top) leaves the run where it is.
        else -> null
    }?.takeUnless { it == 0f }
}

/**
 * `1rem` is the root font size, which this reader serves as the base text size,
 * so a rem length carries over as the same number of ems of the run.
 */
private const val SHARED_REM_TO_EM: Float = 1f

private fun sharedNativeLengthBaselineShift(verticalAlignEm: Float): BaselineShift? =
    BaselineShift(verticalAlignEm.coerceIn(-1f, 1f))

package com.aryan.reader.shared.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer

/** A rolling sheet with live page content and a soft shadow on the page underneath. */
@Composable
fun Modifier.rollingPageCurl(
    pageOffsetProvider: () -> Float,
    paperColor: Color,
    textureBitmap: ImageBitmap? = null,
    textureAlpha: Float = 0f,
    rightToLeft: Boolean = false,
    spread: Boolean = false,
    backwardProvider: () -> Boolean = { false },
    draggingProvider: () -> Boolean = { false }
): Modifier {
    val pageLayer = rememberGraphicsLayer()
    val motion = remember(spread, rightToLeft) { RollingPageMotion() }
    val sheet = remember { RollingPageGeometry() }
    val matrix = remember { Matrix() }

    val darkPaper = sharedReaderPaperIsDark(paperColor)
    val paperTexture = remember(textureBitmap) {
        textureBitmap?.let { ShaderBrush(ImageShader(it, TileMode.Repeated, TileMode.Repeated)) }
    }

    return drawWithContent {
        fun DrawScope.drawPaper() {
            drawRect(paperColor)
            if (paperTexture != null && textureAlpha > 0f) {
                drawRect(paperTexture, alpha = textureAlpha)
            }
        }

        val offset = pageOffsetProvider()
        val width = size.width
        val height = size.height
        if (offset == 0f || offset <= -1f || offset >= 1f || width <= 0f || height <= 0f ||
            (!spread && offset > 0f)
        ) {
            motion.reset()
            drawPaper()
            drawContent()
            return@drawWithContent
        }

        // Both spread slots independently sample the same sheet. Each slot owns
        // one stationary half and one face, so no cross-slot bitmap capture is needed.
        val backward = backwardProvider()
        val reverseSpread = spread && backward
        val front = (offset < 0f) != reverseSpread
        val scene = if (offset < 0f) -offset else 1f - offset
        val progress = motion.progress(scene, backward, spread, draggingProvider())
        sheet.project(progress, spread, width)
        val mirror = rightToLeft != reverseSpread
        fun screen(x: Float) = if (mirror) width - x else x
        val binding = sheet.x[0]
        val fold = sheet.x[sheet.fold]
        val tip = sheet.x[100]
        val faceStart = if (front) sheet.fold else 0
        val faceEnd = if (front) 100 else sheet.fold
        val visibleStart = if (front) fold else tip
        val visibleEnd = if (front) tip else binding

        pageLayer.clip = true
        pageLayer.record {
            drawPaper()
            this@drawWithContent.drawContent()
        }

        if (spread) {
            val a = screen(if (front) 0f else maxOf(binding, tip))
            val b = screen(if (front) fold else width)
            clipRect(left = minOf(a, b), right = maxOf(a, b)) { drawLayer(pageLayer) }
        }

        val strength = minOf(1f, progress * 16f, (1f - progress) * 16f)
        val shade = if (darkPaper) Color.White else Color.Black
        fun shadow(edge: Float, extent: Float) {
            val a = screen(edge)
            val b = screen(edge + extent)
            drawRect(
                Brush.horizontalGradient(
                    0f to shade.copy(alpha = strength * if (darkPaper) 0.11f else 0.26f),
                    0.35f to shade.copy(alpha = strength * 0.08f),
                    1f to Color.Transparent, startX = a, endX = b
                ),
                topLeft = Offset(minOf(a, b), 0f),
                size = Size(kotlin.math.abs(extent), height)
            )
        }
        if (front && spread) shadow(fold, -width * 0.055f)
        if ((!spread || !front) && tip >= binding) shadow(tip, width * if (spread) 0.065f else 0.13f)

        // The outer part occludes the returning face up to the tip. Clip the
        // hidden portion explicitly so either pager draw order gives the same leaf.
        if (visibleEnd <= maxOf(0f, visibleStart)) return@drawWithContent
        val span = (width - binding) * if (front) 1f else -1f
        var column = faceStart
        while (column < faceEnd) {
            val i = column
            column = sheet.stripEnd(i, faceEnd, height)
            val x0 = sheet.x[i]
            val x1 = sheet.x[column]
            val start = maxOf(0f, visibleStart, minOf(x0, x1))
            val end = minOf(width, visibleEnd, maxOf(x0, x1))
            if (end <= start) continue
            val a = screen(start)
            val b = screen(end)
            setCurlStripTransform(
                matrix, height * 0.5f,
                screen(binding + span * (i * 0.01f)), screen(binding + span * (column * 0.01f)),
                screen(x0), screen(x1), sheet.scale[i], sheet.scale[column]
            )
            clipRect(left = minOf(a, b), right = maxOf(a, b)) {
                withTransform({ transform(matrix) }) { drawLayer(pageLayer) }
                val compression = 1f - kotlin.math.abs(x1 - x0) * 100f / (kotlin.math.abs(span) * (column - i))
                if (compression > 0f) drawRect(shade, alpha = compression * strength * 0.18f)
            }
        }
    }
}

/** Map the strip's four corners with a perspective transform so its edges join the next strip. */
private fun setCurlStripTransform(
    matrix: Matrix,
    pivotY: Float,
    sourceX: Float,
    nextSourceX: Float,
    projectedX: Float,
    nextProjectedX: Float,
    heightScale: Float,
    nextHeightScale: Float
) {
    val sourceWidth = nextSourceX - sourceX
    val nearDepth = 1f / heightScale
    val farDepth = 1f / nextHeightScale
    val depthSlope = (farDepth - nearDepth) / sourceWidth
    val depthOffset = nearDepth - depthSlope * sourceX
    val xSlope = (nextProjectedX * farDepth - projectedX * nearDepth) / sourceWidth

    // Compose maps x and y using the first two columns and divides by the fourth.
    // y' = pivotY + (y - pivotY) / depth(x).
    matrix[0, 0] = xSlope
    matrix[3, 0] = projectedX * nearDepth - xSlope * sourceX
    matrix[0, 1] = pivotY * depthSlope
    matrix[3, 1] = pivotY * (depthOffset - 1f)
    matrix[0, 3] = depthSlope
    matrix[3, 3] = depthOffset
}

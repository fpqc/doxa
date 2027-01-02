package io.github.fpqc.doxa.paginatedreader
import io.github.fpqc.doxa.shared.ui.drawFoldedPage

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toIntSize
import io.github.fpqc.composecontent.ResidentMotion
import io.github.fpqc.doxa.shared.ui.LocalPageTurnStyle
import io.github.fpqc.doxa.shared.ui.PageTurnStyle
import io.github.fpqc.doxa.shared.ui.SpreadPageFoldGeometry
import io.github.fpqc.doxa.shared.ui.androidRollingPageCurl
import io.github.fpqc.doxa.shared.ui.drawSharedSpreadSpineCrease
import io.github.fpqc.doxa.shared.ui.sharedPaginatedCurlTranslationX
import io.github.fpqc.doxa.shared.ui.spreadPageCurlFold
import kotlin.math.abs
import timber.log.Timber

// Only native two-page Classic Curl uses this registry. Record the content
// inside the turn modifier, so a reused face never includes another fold.
internal class SpreadFaces {
    private val layers = mutableMapOf<Int, GraphicsLayer>()

    @Composable
    fun record(index: Int): Modifier {
        val layer = rememberGraphicsLayer()
        DisposableEffect(layer, index, this) {
            layers[index] = layer
            onDispose { if (layers[index] === layer) layers.remove(index) }
        }
        return Modifier.drawWithContent {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        }
    }

    fun drawReverse(scope: DrawScope, index: Int, fold: SpreadPageFoldGeometry, rtl: Boolean) {
        val layer = layers[index] ?: return
        with(scope) {
            if (layer.size != size.toIntSize()) return
            // A physical sheet has readable print on its reverse. Map the
            // next spread's outer edge to the dragged corner, keeping text
            // upright as the fold tilts. At completion the transform is identity.
            val x = if (rtl) size.width else 0f
            val tilt = Math.toDegrees(2.0 * kotlin.math.atan2(fold.ny, fold.nx)).toFloat()
            translate(fold.dragX - x, fold.dragY - fold.cornerY) {
                rotate(tilt, Offset(x, fold.cornerY)) {
                    val left = if (rtl) size.width / 2 else 0f
                    clipRect(left, 0f, left + size.width / 2, size.height) { drawLayer(layer) }
                }
            }
        }
    }
}

/**
 * Android benchmark realistic page curl for a pager slot: reads its continuous
 * `pageIndex - pagerPosition` offset every frame, pins the sheet on screen with
 * the counter-translation, and folds it with the shared
 * [spreadPageCurlFold] geometry (mirrored for right-to-left pagination).
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.realisticBookPage(
    pagerState: PagerState,
    pageIndex: Int,
    paperColor: Color,
    isDarkTheme: Boolean,
    touchY: Float?,
    textureBitmap: ImageBitmap? = null,
    textureAlpha: Float = 0f,
    spineCreaseEnabled: Boolean = false,
    faces: SpreadFaces? = null,
    spreadGutterPx: Float = 0f,
    /**
     * The pager's real reading direction, not the raw RTL setting: hosts pass
     * [sharedPaginatedPagerRightToLeft] so the fold and the counter-translation
     * follow the placement the pager actually produced.
     */
    pagerRightToLeft: Boolean = false,
    retained: ResidentMotion? = null,
    retainedStyle: PageTurnStyle? = null,
): Modifier = composed {

    val slot = { (pageIndex - pagerState.currentPage) - pagerState.currentPageOffsetFraction }
    // Stack positions both faces at the origin. Read progress only in layer/draw callbacks.
    val offset: () -> Float = { retained?.pageOffset(pageIndex) ?: slot() }
    val style = if (retained == null) LocalPageTurnStyle.current?.style else retainedStyle
    if (style == PageTurnStyle.PLAY_BOOKS) {
        if (retained != null) return@composed this.androidRollingPageCurl(
            offset, paperColor, textureBitmap, textureAlpha, pagerRightToLeft,
            spread = spineCreaseEnabled,
            backwardProvider = { retained.backward },
            draggingProvider = { retained.dragging }
        )
        val dragging = pagerState.interactionSource.collectIsDraggedAsState()
        return@composed this.graphicsLayer {
            val position = offset()
            if (position > -1f && position <= 1f) {
                translationX = sharedPaginatedCurlTranslationX(slot(), size.width, pagerRightToLeft)
            }
        }.androidRollingPageCurl(
            offset, paperColor, textureBitmap, textureAlpha, pagerRightToLeft,
            spread = spineCreaseEnabled,
            backwardProvider = { pagerState.settledPage > pageIndex - offset() },
            draggingProvider = { dragging.value }
        )
    }

    val textureBrush = remember(textureBitmap) {
        textureBitmap?.let { ShaderBrush(ImageShader(it, TileMode.Repeated, TileMode.Repeated)) }
    }
    val frontPath = remember { Path() }
    val backPath = remember { Path() }
    val reflectedScreenPath = remember { Path() }

    classicPagePlacement(offset, retained == null, pagerRightToLeft)
        .drawWithContent {
            val drawStart = System.nanoTime()
            val pageOffset = offset()
            fun drawPaperBackground() = drawLeafPaper(paperColor, textureBrush, textureAlpha)
            // Turn-only crease: settled spreads stay flat like the iOS reader.
            // The crease, fold line, and lift shading appear only mid-turn.
            if (abs(pageOffset) < 0.001f) {
                drawPaperBackground()
                drawContent()
            }
            else if (pageOffset < 0f && pageOffset > -1f) {
                val progress = -pageOffset
                val w = size.width
                val h = size.height

                val fold = spreadPageCurlFold(
                    width = w,
                    height = h,
                    progress = progress,
                    touchY = touchY,
                    forceBookFlip = spineCreaseEnabled,
                    rightToLeft = pagerRightToLeft
                )

                if (fold.valid) {
                    drawFoldedPage(
                        fold, progress, spineCreaseEnabled, isDarkTheme, frontPath, backPath, reflectedScreenPath,
                        drawFront = {
                            drawPaperBackground()
                            this@drawWithContent.drawContent()
                            // Only the front face owns the gutter. Draw it below the
                            // moving leaf so even an angled corner occludes it.
                            if (spineCreaseEnabled) {
                                drawSharedSpreadSpineCrease(
                                    width = w,
                                    height = h,
                                    paperIsDark = isDarkTheme,
                                    gutterWidthPx = spreadGutterPx,
                                    turnProgress = progress,
                                    visibility = classicSpineVisibility(progress),
                                )
                            }
                        },
                    ) {
                        clipPath(reflectedScreenPath) { drawPaperBackground() }
                        if (faces != null) clipPath(reflectedScreenPath) {
                            faces.drawReverse(this, pageIndex + 1, fold, pagerRightToLeft)
                        }
                    }
                } else {
                    drawPaperBackground()
                    drawContent()
                }
            }
            else {
                drawPaperBackground()
                drawContent()
            }

            val drawDuration = (System.nanoTime() - drawStart) / 1_000_000.0
            if (drawDuration > 12.0) { // Log slow frames (anything near the 16ms frame budget)
                Timber.tag("PageTurnFixDiag").w("Slow Draw on Page $pageIndex: ${drawDuration}ms")
            }
        }
        .then(faces?.record(pageIndex) ?: Modifier)
}

private fun Modifier.classicPagePlacement(offset: () -> Float, counterTranslate: Boolean, rtl: Boolean): Modifier =
    graphicsLayer {
        val position = offset()
        if (counterTranslate && position > -1f && position <= 1f) {
            translationX = sharedPaginatedCurlTranslationX(position, size.width, rtl)
        }
        if (position != 0f) {
            shadowElevation = 10f
            shape = RectangleShape
            clip = false
        }
    }

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLeafPaper(
    paperColor: Color, textureBrush: Brush?, textureAlpha: Float,
) {
    drawRect(color = paperColor)
    if (textureBrush != null && textureAlpha > 0f) drawRect(textureBrush, alpha = textureAlpha)
}

// The dragged edge crosses the spine halfway through the spread sweep.
// Use geometric progress so a reverse drag retraces exactly the same frames.
internal fun classicSpineVisibility(progress: Float): Float {
    if (progress <= 0f || progress >= 0.5f) return 0f
    return kotlin.math.sin(progress * 2 * kotlin.math.PI).toFloat()
}

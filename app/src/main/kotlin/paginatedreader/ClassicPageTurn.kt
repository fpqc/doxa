package io.github.fpqc.doxa.paginatedreader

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

    this
        .graphicsLayer {
            val pageOffset = offset()

            // The pager mirrors its placement under reverseLayout, so the
            // counter-translation that pins the curling page on screen flips
            // sign for right-to-left pagination. See
            // sharedPaginatedCurlTranslationX.
            if (retained == null && pageOffset <= 1f && pageOffset > -1f) {
                translationX = sharedPaginatedCurlTranslationX(
                    pageOffset = slot(),
                    slotWidth = size.width,
                    rightToLeftPagination = pagerRightToLeft
                )
            }

            if (pageOffset != 0f) {
                shadowElevation = 10f
                shape = RectangleShape
                clip = false
            }
        }
        .drawWithContent {
            val drawStart = System.nanoTime()
            val pageOffset = offset()
            fun drawPaperBackground() {
                drawRect(color = paperColor)
                if (textureBrush != null && textureAlpha > 0f) {
                    drawRect(
                        brush = textureBrush,
                        blendMode = BlendMode.SrcOver,
                        alpha = textureAlpha
                    )
                }
            }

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

                // One fold for every host: :shared owns the geometry (corner
                // peel for single pages, spine-hinged book leaf for spreads)
                // and mirrors it horizontally for right-to-left pagination, so
                // Android and iOS can never drift apart.
                val fold = spreadPageCurlFold(
                    width = w,
                    height = h,
                    progress = progress,
                    touchY = touchY,
                    forceBookFlip = spineCreaseEnabled,
                    rightToLeft = pagerRightToLeft
                )

                if (fold.valid) {
                    val midX = fold.midX
                    val midY = fold.midY
                    val nx = fold.nx
                    val ny = fold.ny

                    val huge = w * 3f
                    val vx = -ny

                    val p1X = midX + vx * huge
                    val p1Y = midY + nx * huge
                    val p2X = midX - vx * huge
                    val p2Y = midY - nx * huge

                    frontPath.rewind()
                    frontPath.moveTo(p1X, p1Y)
                    frontPath.lineTo(p2X, p2Y)
                    frontPath.lineTo(p2X - nx * huge, p2Y - ny * huge)
                    frontPath.lineTo(p1X - nx * huge, p1Y - ny * huge)
                    frontPath.close()

                    clipPath(frontPath) {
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
                    }

                    // Lifting-paper sheen on the book leaf beside the fold,
                    // peaking half-turn. Corner peels keep their flat front.
                    if (spineCreaseEnabled) {
                        val lift = kotlin.math.sin(progress * kotlin.math.PI).toFloat()
                        if (lift > 0.01f) {
                            val sheenWidth = 10.dp.toPx() + 26.dp.toPx() * lift
                            val sheenColor = if (isDarkTheme) {
                                Color.White.copy(alpha = 0.07f * lift)
                            } else {
                                Color.White.copy(alpha = 0.12f * lift)
                            }
                            val sheenBrush = Brush.linearGradient(
                                colors = listOf(Color.Transparent, sheenColor),
                                start = Offset(midX - nx * sheenWidth, midY - ny * sheenWidth),
                                end = Offset(midX, midY)
                            )
                            clipPath(frontPath) {
                                drawRect(sheenBrush)
                            }
                        }
                    }

                    // Book leaf (spread + realistic): shadow peaks at half-turn
                    // when the fold hinges at the crease. Single keeps shrink.
                    val shadowWidth = if (spineCreaseEnabled) {
                        val lift = kotlin.math.sin(progress * kotlin.math.PI).toFloat()
                        (10.dp.toPx() + 30.dp.toPx() * lift).coerceAtLeast(10.dp.toPx())
                    } else {
                        (40.dp.toPx() * (1f - progress)).coerceAtLeast(10.dp.toPx())
                    }
                    backPath.rewind()
                    backPath.moveTo(p1X, p1Y)
                    backPath.lineTo(p2X, p2Y)
                    backPath.lineTo(p2X + nx * huge, p2Y + ny * huge)
                    backPath.lineTo(p1X + nx * huge, p1Y + ny * huge)
                    backPath.close()

                    val dropShadowBrush = Brush.linearGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.4f), Color.Transparent),
                        start = Offset(midX, midY),
                        end = Offset(midX + nx * shadowWidth, midY + ny * shadowWidth)
                    )
                    clipRect(0f, 0f, w, h) {
                        drawPath(backPath, dropShadowBrush)
                    }

                    fun reflect(px: Float, py: Float): Offset {
                        val vX = px - midX
                        val vY = py - midY
                        val dist = vX * nx + vY * ny
                        return Offset(px - 2 * dist * nx, py - 2 * dist * ny)
                    }

                    val rTL = reflect(0f, 0f)
                    val rTR = reflect(w, 0f)
                    val rBR = reflect(w, h)
                    val rBL = reflect(0f, h)

                    reflectedScreenPath.rewind()
                    reflectedScreenPath.moveTo(rTL.x, rTL.y)
                    reflectedScreenPath.lineTo(rTR.x, rTR.y)
                    reflectedScreenPath.lineTo(rBR.x, rBR.y)
                    reflectedScreenPath.lineTo(rBL.x, rBL.y)
                    reflectedScreenPath.close()

                    clipRect(0f, 0f, w, h) {
                        clipPath(frontPath) {
                            drawPath(reflectedScreenPath, color = paperColor)
                            if (textureBrush != null && textureAlpha > 0f) {
                                clipPath(reflectedScreenPath) {
                                    drawRect(
                                        brush = textureBrush,
                                        blendMode = BlendMode.SrcOver,
                                        alpha = textureAlpha
                                    )
                                }
                            }
                            if (faces != null) clipPath(reflectedScreenPath) {
                                faces.drawReverse(this, pageIndex + 1, fold, pagerRightToLeft)
                            }
                            val flapTint = if (isDarkTheme) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
                            drawPath(reflectedScreenPath, color = flapTint)

                            val innerShadowWidth = shadowWidth * 0.7f
                            val innerShadowBrush = Brush.linearGradient(
                                colors = listOf(Color.Black.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.05f), Color.Transparent),
                                start = Offset(midX, midY),
                                end = Offset(midX - nx * innerShadowWidth, midY - ny * innerShadowWidth)
                            )
                            drawPath(reflectedScreenPath, innerShadowBrush)

                            drawPath(
                                path = reflectedScreenPath,
                                color = if (isDarkTheme) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.15f),
                                style = Stroke(width = 1.dp.toPx())
                            )
                        }

                        val foldAlpha = if (spineCreaseEnabled) 0.16f else 0.1f
                        drawLine(
                            color = if (isDarkTheme) Color.White.copy(alpha = foldAlpha) else Color.Black.copy(alpha = foldAlpha),
                            start = Offset(p1X, p1Y),
                            end = Offset(p2X, p2Y),
                            strokeWidth = 1.dp.toPx()
                        )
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

// The dragged edge crosses the spine halfway through the spread sweep.
// Use geometric progress so a reverse drag retraces exactly the same frames.
internal fun classicSpineVisibility(progress: Float): Float {
    if (progress <= 0f || progress >= 0.5f) return 0f
    return kotlin.math.sin(progress * 2 * kotlin.math.PI).toFloat()
}

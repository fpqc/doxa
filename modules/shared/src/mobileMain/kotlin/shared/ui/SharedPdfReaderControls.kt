package io.github.fpqc.doxa.shared.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.LocalEInkDisplay

/**
 * Jump-history bar: back / clear / forward, each weighted equally. Android
 * benchmark (`pdf/PdfToolbars.kt`).
 *
 * Visibility animation is the caller's responsibility so each host can keep its
 * own enter/exit spec.
 *
 * @param labels localized captions and content descriptions.
 */
@Composable
fun SharedMobilePdfJumpHistoryBar(
    backPage: Int?,
    forwardPage: Int?,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onClear: () -> Unit,
    labels: SharedPdfJumpHistoryBarLabels,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onBack, enabled = backPage != null, modifier = Modifier.weight(1f)) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = labels.jumpBack,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = backPage?.let { labels.page(it + 1) }.orEmpty(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = onClear, modifier = Modifier.weight(1f)) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = labels.clear,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(labels.clear, maxLines = 1)
            }
            TextButton(onClick = onForward, enabled = forwardPage != null, modifier = Modifier.weight(1f)) {
                Text(
                    text = forwardPage?.let { labels.page(it + 1) }.orEmpty(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = labels.jumpForward,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/** Localized strings for [SharedMobilePdfJumpHistoryBar]. */
data class SharedPdfJumpHistoryBarLabels(
    val jumpBack: String,
    val jumpForward: String,
    val clear: String,
    /** 1-based page caption, e.g. `"Page 7"`. */
    val page: (Int) -> String
)

/**
 * Full-bleed tap-swallowing overlay shown while page-scrubbing, with a centred
 * page-range card. Android benchmark (`pdf/PdfNavigationUI.kt:156`).
 */
@Composable
fun SharedMobilePdfPageScrubbingOverlay(
    label: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) {},
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .background(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 24.dp, vertical = 16.dp)
        ) {
            Icon(
                SharedReaderIcons.Slider,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Android parity (PdfPageRendering.OcrProcessingIndicator): a pulsing primary
 * ring at the touch point while selection OCR runs on a scanned page. The
 * expanding stroke fades out so the reader can see recognition is happening
 * without blocking the gesture.
 */
@Composable
fun SharedMobilePdfOcrProcessingIndicator(position: Offset) {
    // An expanding, fading ring is drawn with a new alpha on every frame: on an e-ink
    // panel that is a full-waveform repaint per frame around the touch point, which is
    // the most expensive thing the screen can do. A steady ring says the same thing and
    // costs one repaint.
    if (LocalEInkDisplay.current.enabled) {
        val color = MaterialTheme.colorScheme.primary
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = color,
                radius = 36.dp.toPx(),
                center = position,
                style = Stroke(width = 3.dp.toPx()),
            )
        }
        return
    }
    val infiniteTransition = rememberInfiniteTransition(label = "ocr_indicator_transition")
    val animatedRadius by infiniteTransition.animateFloat(
        initialValue = 20f,
        targetValue = 120f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ocr_radius",
    )
    val animatedAlpha by infiniteTransition.animateFloat(
        initialValue = 0.8f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ocr_alpha",
    )
    val color = MaterialTheme.colorScheme.primary

    Canvas(modifier = Modifier.fillMaxSize()) {
        drawCircle(
            color = color.copy(alpha = animatedAlpha),
            radius = animatedRadius,
            center = position,
            style = Stroke(width = (4.dp * animatedAlpha).toPx()),
        )
    }
}

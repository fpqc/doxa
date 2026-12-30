package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** All distances are relative to the reader viewport, below the status inset. */
internal class OverviewChrome(
    val toolsAbove: Dp,
    val toolsBelow: Dp,
    val captionCenter: Dp,
    // The host already excluded this strip from the reader's measured viewport.
    val paperInset: Dp = 0.dp,
    val paper: Modifier = Modifier,
    val caption: @Composable (Int) -> String?,
)

internal data class PreviewFrame(val scale: Float, val top: Dp, val captionCenter: Dp)

// Reserve the actual toolbar, slider and return-marker space before sizing the
// thumbnail. Paginate at reading size even if the preview has to shrink.
internal fun previewFrame(width: Dp, height: Dp, chrome: OverviewChrome?): PreviewFrame {
    if (chrome == null || height <= 0.dp) return PreviewFrame(.7f, height * .15f, 0.dp)
    val landscape = width > height
    val top = chrome.toolsAbove + 6.dp
    val room = height - top - chrome.toolsBelow - 6.dp
    val line = chrome.captionCenter
    val gap = when {
        line == 0.dp || room < 76.dp -> 0.dp
        // Tighten the caption gap before reducing the landscape preview.
        landscape && room < height * .40f + line + 16.dp -> minOf(line, 24.dp)
        room >= 156.dp + line -> line
        else -> minOf(line, 24.dp)
    }
    val band = if (gap > 0.dp) gap + 16.dp else 0.dp
    val limit = if (landscape) .40f else .70f
    val fullHeight = height + chrome.paperInset
    val scale = ((room - band) / fullHeight).coerceIn(.05f, limit)
    val paper = fullHeight * scale
    val start = top + ((room - band - paper) / 2).coerceAtLeast(0.dp)
    return PreviewFrame(scale, start, if (gap > 0.dp) start + paper + gap else 0.dp)
}

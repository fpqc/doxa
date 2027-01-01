package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ReaderTool

/** Stable identifiers for the EPUB reader chrome (automation + accessibility). */
internal object SharedMobileEpubAxTags {
    const val TOP_BAR = "EpubTopBar"
    const val TITLE = "EpubTitle"
    const val MORE = "EpubMore"

    /**
     * The narration toggle, present only for a book that has media overlays.
     *
     * Conditional rather than always-rendered because a book without a publisher's recording must
     * not show a button that does nothing, so a test has to assert on its presence, not its label.
     */
    const val MEDIA_OVERLAY = "EpubMediaOverlay"
}

/**
 * Blocking busy overlay: dims the reader background, swallows taps, and shows a
 * spinner with a caption. Android benchmark
 * (`epubreader/EpubReaderOverlayLayers.kt:60`).
 */
@Composable
fun SharedMobileEpubLoading(label: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.6f))
            .clickable(enabled = true) {},
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

/** The host supplies the tool row, shade and search field. The tab strip overlays the
 * reader with the rest of the chrome and never changes the pagination reserve. */
@Composable
fun SharedMobileEpubTopBar(
    title: String,
    barActions: @Composable () -> Unit,
    titleFileInfoLabel: String? = null,
    topInset: Dp = 0.dp,
    onOpenShade: () -> Unit,
    onBack: () -> Unit,
    onFileInfo: () -> Unit,
    hasMediaOverlayNarration: Boolean = false,
    isMediaOverlayActive: Boolean = false,
    onToggleMediaOverlay: () -> Unit = {},
    isSearchActive: Boolean = false,
    searchContent: (@Composable RowScope.() -> Unit)? = null,
    tabStrip: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val backText = readerString("tooltip_back", "Back")
    val backDescription = readerString("tooltip_back_desc", "Exit the reader and return to the home screen")
    val backContentDescription = readerString("action_back", "Back")
    val moreText = readerString("tooltip_more_options", "More Options")
    val moreDescription = readerString(
        "tooltip_more_options_desc",
        "Access reading mode, bookmarks, and advanced settings"
    )
    val moreContentDescription = readerString("content_desc_more_options", "More Options")
    Column(modifier = modifier) {
        SharedReaderToolbarSurface(
            height = SharedReaderEpubTopBarHeight + topInset,
            edge = SharedReaderBarEdge.TOP,
            modifier = Modifier.testTag(SharedMobileEpubAxTags.TOP_BAR)
        ) {
            SharedEpubTopToolbarRow(topInset = topInset) {
                if (isSearchActive && searchContent != null) {
                    searchContent()
                } else {
                    SharedTooltipIconButton(
                        text = backText,
                        description = backDescription,
                        onClick = onBack,
                        modifier = Modifier.semantics { contentDescription = backContentDescription }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    ReaderBookTitle(title, titleFileInfoLabel, onFileInfo,
                        Modifier.weight(1f).testTag(SharedMobileEpubAxTags.TITLE))
                    barActions()
                    if (hasMediaOverlayNarration) {
                        // Announce the current action while keeping the tooltip label stable.
                        val narrationActionDescription = readerString(
                            if (isMediaOverlayActive) "content_desc_media_overlay_stop" else "content_desc_media_overlay_start",
                            if (isMediaOverlayActive) "Stop narration" else "Start narration"
                        )
                        SharedTooltipIconButton(
                            text = readerString("media_overlay_title", "Narration"),
                            description = narrationActionDescription,
                            onClick = onToggleMediaOverlay,
                            modifier = Modifier
                                .testTag(SharedMobileEpubAxTags.MEDIA_OVERLAY)
                                .semantics { contentDescription = narrationActionDescription }
                        ) {
                            Icon(
                                // Auto-mirrored like the drawable it replaces: the speaker has to face
                                // the sound in an RTL layout.
                                SharedReaderIcons.VolumeUp,
                                contentDescription = null,
                                tint = if (isMediaOverlayActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                    SharedTooltipIconButton(
                        text = moreText,
                        description = moreDescription,
                        onClick = onOpenShade,
                        modifier = Modifier.testTag(SharedMobileEpubAxTags.MORE)
                            .semantics { contentDescription = moreContentDescription }
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        if (tabStrip != null) {
            // Same surface and hairline as the toolbar so the two read as one chrome block; the
            // strip itself paints no fill in this mode.
            SharedReaderToolbarSurface(edge = SharedReaderBarEdge.TOP) { tabStrip() }
        }
    }
}

/** Tool placement used when converting saved Android toolbar preferences. */
val SharedMobileEpubToolbarTools = setOf(
    ReaderTool.THEME,
    ReaderTool.SLIDER,
    ReaderTool.TOC,
    ReaderTool.FORMAT,
    ReaderTool.SEARCH,
    ReaderTool.TTS_CONTROLS,
    ReaderTool.BRIGHTNESS,
    ReaderTool.SCREEN_ORIENTATION,
    ReaderTool.PERCEPTION_LINES,
    ReaderTool.DICTIONARY,
    ReaderTool.AI_FEATURES
)

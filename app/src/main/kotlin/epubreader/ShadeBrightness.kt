package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.shared.ui.rememberControlledSliderState
import androidx.compose.foundation.background
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.shared.ui.SharedReaderIcons
import io.github.fpqc.doxa.ReaderBrightnessEffect
import io.github.fpqc.doxa.ReaderBrightnessSettings
import kotlin.math.roundToInt

// Zero follows Android. Preserve the last manual value for the full brightness sheet.
internal fun ReaderBrightnessSettings.atPercent(percent: Int) = if (percent <= 0) {
    copy(useSystemBrightness = true)
} else {
    ReaderBrightnessSettings(false, percent.coerceAtMost(100) / 100f)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShadeBrightness(
    settings: ReaderBrightnessSettings,
    onCommit: (ReaderBrightnessSettings) -> Unit,
    openDetails: () -> Unit,
) {
    var preview by remember(settings) { mutableStateOf(settings) }
    // Only the shade window needs to change during drag. Persist once on release.
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    ReaderBrightnessEffect(window, preview)
    val percent = if (preview.useSystemBrightness) 0 else (preview.safeCustomBrightness * 100).roundToInt()
    val value = if (percent == 0) stringResource(R.string.app_theme_mode_system)
        else stringResource(R.string.reader_brightness_percent, percent)
    val label = stringResource(R.string.reader_brightness_title)
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(CircleShape)
        .background(colors.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        // Match the fill to the slider's actual hit area beside the details button.
        Row(Modifier.matchParentSize()) {
            Spacer(Modifier.width(48.dp).fillMaxHeight().background(
                if (percent == 0) colors.surfaceContainerHighest else colors.primary))
            Box(Modifier.weight(1f)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(percent / 100f).background(colors.primary))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = openDetails, modifier = Modifier.size(48.dp)) {
                Icon(SharedReaderIcons.Contrast, label, Modifier.background(colors.surfaceContainerHighest,
                    CircleShape).padding(5.dp).size(22.dp), tint = colors.onSurface)
            }
            // Leave Back available on the rest of the shade, including the details icon.
            Box(Modifier.weight(1f).systemGestureExclusion().testTag("BrightnessTrack"),
                contentAlignment = Alignment.CenterEnd) {
                Row(Modifier.fillMaxWidth().padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End) {
                    if (preview.useSystemBrightness) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            Spacer(Modifier.fillMaxWidth().height(3.dp).background(colors.outline, CircleShape))
                            Spacer(Modifier.size(12.dp).background(colors.primary, CircleShape))
                        }
                    }
                    Text(value, Modifier.background(colors.surfaceContainerHighest, CircleShape)
                        .padding(horizontal = 8.dp, vertical = 3.dp).clearAndSetSemantics {},
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
                }
                Slider(
                    state = rememberControlledSliderState(percent.toFloat(), 0f..100f, steps = 99),
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = label
                        stateDescription = value
                    },
                    onValueChange = { preview = settings.atPercent(it.roundToInt()) },
                    onValueChangeFinished = { if (preview != settings) onCommit(preview) },
                    thumb = {}, track = { Spacer(Modifier.fillMaxWidth().height(48.dp)) },
                )
            }
        }
    }
}

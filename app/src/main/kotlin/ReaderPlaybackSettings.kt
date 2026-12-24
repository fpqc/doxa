package io.github.fpqc.doxa

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.epubreader.*
import io.github.fpqc.doxa.tts.ReaderTtsOverlaySize
import io.github.fpqc.doxa.tts.loadReaderTtsOverlaySize
import io.github.fpqc.doxa.tts.saveReaderTtsOverlaySize

@Composable
internal fun ReaderPlaybackSettings(apply: (Float, Float) -> Unit) {
    val context = LocalContext.current
    var rate by remember { mutableFloatStateOf(loadTtsSpeechRate(context)) }
    var pitch by remember { mutableFloatStateOf(loadTtsPitch(context)) }
    var sync by remember { mutableStateOf(loadReadAloudSync(context)) }
    var size by remember { mutableStateOf(loadReaderTtsOverlaySize(context)) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Text(stringResource(R.string.tts_speed_label, "%.1f".format(rate)))
        Slider(rate, { rate = it }, valueRange = .5f..3f, steps = 24, onValueChangeFinished = {
            saveTtsSpeechRate(context, rate)
            apply(rate, pitch)
        })
        Text(stringResource(R.string.tts_pitch_label, "%.1f".format(pitch)))
        Slider(pitch, { pitch = it }, valueRange = .5f..2f, steps = 14, onValueChangeFinished = {
            saveTtsPitch(context, pitch)
            apply(rate, pitch)
        })
        ReaderPreferenceSwitch(R.string.tts_sync_pages, sync) {
            sync = it
            saveReadAloudSync(context, it)
        }
        var highlightWords by remember { mutableStateOf(loadWordHighlight(context)) }
        ReaderPreferenceSwitch(R.string.tts_highlight_word, highlightWords) {
            highlightWords = it
            saveWordHighlight(context, it)
        }
        Text(stringResource(R.string.tts_controller_size))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ReaderTtsOverlaySize.entries.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = size == option,
                    shape = SegmentedButtonDefaults.itemShape(index, ReaderTtsOverlaySize.entries.size),
                    onClick = {
                        size = option
                        saveReaderTtsOverlaySize(context, option)
                    },
                ) {
                    Text(stringResource(when (option) {
                        ReaderTtsOverlaySize.SMALL -> R.string.tts_size_small
                        ReaderTtsOverlaySize.MEDIUM -> R.string.app_contrast_medium
                        ReaderTtsOverlaySize.LARGE -> R.string.tts_size_large
                    }))
                }
            }
        }
    }
}

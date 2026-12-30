package io.github.fpqc.doxa.epubreader

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import kotlin.math.roundToInt

private const val DOUBLE_TAP = "epub_double_tap_zoom"
private const val OVERVIEW_DELAY = "epub_overview_delay_twelfths"
private const val PREVIEW_INTERVAL = "epub_slider_preview_ms"
private const val ANIMATE_SCRUB = "epub_animate_slider_jumps"
private const val defaultPreviewMillis = 13
private val previewRange = 1..30
private val delayRange = 4..16
private const val defaultDelay = 8

/** One step is 1/12 of the platform timeout. Eight steps preserves the two-thirds default. */
internal data class EbookGestureSettings(
    val doubleTap: Boolean = true,
    val delaySteps: Int = defaultDelay,
    val previewMillis: Int = defaultPreviewMillis,
    val animateScrub: Boolean = true,
) {
    fun timeout(config: ViewConfiguration): Long =
        (config.doubleTapTimeoutMillis * delaySteps.coerceIn(delayRange) / 12)
            .coerceAtLeast(config.doubleTapMinTimeMillis)
}

internal fun SharedPreferences.gestureSettings() = EbookGestureSettings(
    getBoolean(DOUBLE_TAP, true), getInt(OVERVIEW_DELAY, defaultDelay).coerceIn(delayRange),
    getInt(PREVIEW_INTERVAL, defaultPreviewMillis).coerceIn(previewRange),
    getBoolean(ANIMATE_SCRUB, true),
)

@Composable
private fun gestureStore(): SharedPreferences {
    val context = LocalContext.current
    return remember(context) { context.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE) }
}

// Listen once per active reader. Drawing, animation and pointer events never access storage.
@Composable
internal fun rememberEbookGestureSettings(): State<EbookGestureSettings> {
    val store = gestureStore()
    val settings = remember(store) { mutableStateOf(store.gestureSettings()) }
    DisposableEffect(store) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == null || key == DOUBLE_TAP || key == OVERVIEW_DELAY || key == PREVIEW_INTERVAL || key == ANIMATE_SCRUB) settings.value = prefs.gestureSettings()
        }
        store.registerOnSharedPreferenceChangeListener(listener)
        settings.value = store.gestureSettings()
        onDispose { store.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return settings
}

@Composable
internal fun AdvancedEbookGestures() {
    val store = gestureStore()
    val settings by rememberEbookGestureSettings()
    val config = LocalViewConfiguration.current
    var steps by remember(settings.delaySteps) { mutableIntStateOf(settings.delaySteps) }
    val label = stringResource(R.string.epub_overview_timeout)
    val duration = stringResource(R.string.epub_timeout_ms, settings.copy(delaySteps = steps).timeout(config))

    ReaderPreferenceSwitch(R.string.epub_double_tap_zoom, settings.doubleTap) {
        store.edit().putBoolean(DOUBLE_TAP, it).apply()
    }
    Text(stringResource(if (settings.doubleTap) R.string.epub_timeout_help else R.string.epub_double_tap_off),
        style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Text(if (settings.doubleTap) duration else stringResource(R.string.epub_immediate))
        TextButton(onClick = {
            steps = defaultDelay
            store.edit().remove(OVERVIEW_DELAY).apply()
        }, enabled = settings.doubleTap && steps != defaultDelay) {
            Text(stringResource(R.string.action_reset))
        }
    }
    Slider(
        value = steps.toFloat(),
        onValueChange = { steps = it.roundToInt() },
        onValueChangeFinished = { store.edit().putInt(OVERVIEW_DELAY, steps).apply() },
        enabled = settings.doubleTap,
        valueRange = delayRange.first.toFloat()..delayRange.last.toFloat(),
        steps = delayRange.last - delayRange.first - 1,
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = label
            if (settings.doubleTap) stateDescription = duration
        },
    )

    ReaderPreferenceSwitch(R.string.trial_scrub_animate, settings.animateScrub) {
        store.edit().putBoolean(ANIMATE_SCRUB, it).apply()
    }
    var interval by remember(settings.previewMillis) { mutableIntStateOf(settings.previewMillis) }
    val preview = stringResource(R.string.trial_scrub_interval, interval)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(preview, Modifier.weight(1f))
        TextButton(onClick = {
            interval = defaultPreviewMillis
            store.edit().remove(PREVIEW_INTERVAL).apply()
        }, enabled = interval != defaultPreviewMillis) {
            Text(stringResource(R.string.action_reset))
        }
    }
    Slider(
        value = interval.toFloat(),
        onValueChange = { interval = it.roundToInt() },
        onValueChangeFinished = { store.edit().putInt(PREVIEW_INTERVAL, interval).apply() },
        valueRange = previewRange.first.toFloat()..previewRange.last.toFloat(),
        steps = previewRange.last - previewRange.first - 1,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = preview },
    )
}

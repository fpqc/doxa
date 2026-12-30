package io.github.fpqc.doxa

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.fpqc.doxa.epubreader.EpubReflowOverlay
import io.github.fpqc.doxa.epubreader.ReaderExperiments
import io.github.fpqc.doxa.shared.ui.PageTurnStyle
import androidx.compose.foundation.selection.selectable
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val LocalCloudLibraryDemo = staticCompositionLocalOf<CloudLibraryDemo?> { null }

// Only the library composition owns this animation timeline. No file handles, catalog or SFTP client.
internal class CloudLibraryDemo(private val scope: CoroutineScope) {
    var enabled by mutableStateOf(false)
        private set
    private val states = mutableStateMapOf<String, LibraryTransfer>()
    private val rings = mutableStateMapOf<String, Animatable<Float, androidx.compose.animation.core.AnimationVector1D>>()

    fun enable(value: Boolean) {
        enabled = value
        reset()
    }

    fun reset() {
        states.clear()
        rings.clear()
    }

    fun state(id: String, original: LibraryTransfer) = states[id] ?: original
    fun progress(id: String) = rings[id]

    fun play(id: String, action: LibraryTransfer, reduceMotion: Boolean) {
        if (!enabled || id in rings) return
        if (action == LibraryTransfer.DOWNLOADED) {
            states[id] = LibraryTransfer.DOWNLOAD
            return
        }
        if (reduceMotion) {
            states[id] = LibraryTransfer.DOWNLOADED
            return
        }
        val ring = Animatable(0f)
        rings[id] = ring
        scope.launch {
            ring.animateTo(1f, tween(TRANSFER_SWEEP_MS, easing = LinearEasing))
            // A reset or a new take invalidates any pending completion.
            if (rings[id] === ring) {
                states[id] = LibraryTransfer.DOWNLOADED
                rings.remove(id)
            }
        }
    }
}

@Composable
internal fun DemoAnimationSettings(demo: CloudLibraryDemo) {
    Row(
        Modifier.fillMaxWidth().toggleable(demo.enabled, role = Role.Switch, onValueChange = demo::enable)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(cloudText(R.string.cl_lib_demo_transfer_animations), style = MaterialTheme.typography.titleSmall)
            Text(cloudText(R.string.cl_lib_simulate_transfers_for_this_session_no_files_are),
                style = MaterialTheme.typography.bodySmall)
        }
        Switch(demo.enabled, null)
    }
    if (demo.enabled) TextButton(demo::reset) { Text(cloudText(R.string.cl_lib_reset_demo)) }
}

private enum class PreviewScene { NIGHTS, BINDER }

// Keep previews independent of the queue and the reader. Neither button can approve real work.
@Composable
private fun DoxaTanPreviews() {
    var scene by remember { mutableStateOf<PreviewScene?>(null) }
    val close = { scene = null }
    Text(stringResource(R.string.cl_lib_preview), style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = 8.dp))
    TextButton({ scene = PreviewScene.NIGHTS }) {
        Text(stringResource(R.string.cl_lib_one_thousand_and_one_books))
    }
    TextButton({ scene = PreviewScene.BINDER }) {
        Text(stringResource(R.string.cl_lib_bookbinder))
    }
    when (scene) {
        PreviewScene.NIGHTS -> SftpSizeDialog(atLimit = true, heed = close, proceed = close)
        PreviewScene.BINDER -> Dialog(onDismissRequest = close,
            properties = DialogProperties(usePlatformDefaultWidth = false)) {
            EpubReflowOverlay(restoring = true, background = MaterialTheme.colorScheme.surface,
                foreground = MaterialTheme.colorScheme.onSurface)
            LaunchedEffect(Unit) {
                // Allow the real overlay its 150 ms reveal delay, then three seconds for a screenshot.
                delay(150L + 3_000L)
                close()
            }
        }
        null -> Unit
    }
}

private val jobs = listOf(
    R.drawable.doxa_tan_agent to cloudText(R.string.cl_lib_doxa_tan_secret_agent),
    R.drawable.doxa_tan_construction to cloudText(R.string.cl_lib_doxa_tan_construction_worker),
)

@Composable
private fun DoxaTanGallery() {
    var index by remember { mutableIntStateOf(0) }
    fun nextJob() { index = (index + 1) % jobs.size }
    val (art, description) = jobs[index]
    Image(
        painterResource(art),
        contentDescription = description,
        modifier = Modifier.fillMaxWidth().aspectRatio(1.5f)
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { nextJob() }) }
            .semantics { onClick(cloudText(R.string.cl_lib_show_next_job)) { nextJob(); true } },
    )
}

// Delay the Home account action only long enough to distinguish it from a tap sequence.
@Composable
internal fun rememberHomeLogoClick(demo: CloudLibraryDemo, openAccount: () -> Unit): () -> Unit {
    var taps by remember { mutableIntStateOf(0) }
    var showAgent by remember { mutableStateOf(false) }
    val account by rememberUpdatedState(openAccount)
    if (taps > 0) LaunchedEffect(taps) {
        delay(if (taps == 1) 320L else 550L)
        if (taps == 1) account()
        taps = 0
    }
    if (showAgent) {
        AlertDialog(
            onDismissRequest = {},
            properties = androidx.compose.ui.window.DialogProperties(
                dismissOnBackPress = false, dismissOnClickOutside = false
            ),
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    DoxaTanGallery()
                    Text(cloudText(R.string.cl_lib_agent), Modifier.align(Alignment.CenterHorizontally),
                        style = MaterialTheme.typography.headlineSmall)
                    DemoAnimationSettings(demo)
                    DoxaTanPreviews()
                    ScrubExperiment()
                    val enabled = ReaderExperiments.composeContent
                    Row(
                        Modifier.fillMaxWidth().toggleable(enabled, enabled = android.os.Build.VERSION.SDK_INT >= 35, role = Role.Switch) {
                            ReaderExperiments.composeContent = it
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(cloudText(R.string.cl_lib_compose_content), style = MaterialTheme.typography.titleSmall)
                            Text(cloudText(R.string.cl_lib_use_prepared_epub_pages_in_reading_and_overview),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(enabled, null, enabled = android.os.Build.VERSION.SDK_INT >= 35)
                    }
                    if (enabled) {
                        if (BuildConfig.DEBUG) io.github.fpqc.doxa.paginatedreader.RenderComparison.controls()
                        for ((label, style) in listOf(
                            cloudText(R.string.cl_lib_slide) to null,
                            cloudText(R.string.cl_lib_classic_curl) to PageTurnStyle.IBOOKS,
                            cloudText(R.string.cl_lib_rolling_curl) to PageTurnStyle.PLAY_BOOKS,
                        )) {
                            val selected = ReaderExperiments.pager.style(io.github.fpqc.doxa.shared.ui.LocalPageTurnStyle.current?.style) == style
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .selectable(selected, role = Role.RadioButton) { ReaderExperiments.pager.select(style) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected, null)
                                Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ showAgent = false }) { Text(stringResource(R.string.action_ok)) } },
        )
    }
    return {
        if (!showAgent) taps++
        if (taps == 10) {
            taps = 0
            showAgent = true
        }
    }
}

@Composable
internal fun ScrubExperiment() {
    val animated = ReaderExperiments.animateScrub
    val interval = ReaderExperiments.previewMillis
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Row(
        Modifier.fillMaxWidth().toggleable(animated, role = Role.Switch) {
            ReaderExperiments.animateScrub = it
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.trial_scrub_animate), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Switch(animated, null)
    }
    Text(stringResource(R.string.trial_scrub_interval, interval), style = MaterialTheme.typography.bodyMedium)
    Slider(
        value = interval.toFloat(),
        onValueChange = { ReaderExperiments.previewMillis = (it / 10f).roundToInt() * 10 },
        valueRange = 20f..500f,
        steps = 47,
    )
    TextButton(onClick = {
        ReaderExperiments.previewMillis = ReaderExperiments.DEFAULT_PREVIEW_MS
        ReaderExperiments.animateScrub = true
    }) { Text(stringResource(R.string.trial_scrub_reset)) }
}

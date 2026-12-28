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
            Text("Demo transfer animations", style = MaterialTheme.typography.titleSmall)
            Text("Simulate transfers for this session. No files are sent, saved or removed.",
                style = MaterialTheme.typography.bodySmall)
        }
        Switch(demo.enabled, null)
    }
    if (demo.enabled) TextButton(demo::reset) { Text("Reset demo") }
}

private val jobs = listOf(
    R.drawable.doxa_tan_agent to "Doxa-tan, secret agent",
    R.drawable.doxa_tan_construction to "Doxa-tan, construction worker",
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
            .semantics { onClick("Show next job") { nextJob(); true } },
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
                    Text("Agent δ", Modifier.align(Alignment.CenterHorizontally),
                        style = MaterialTheme.typography.headlineSmall)
                    DemoAnimationSettings(demo)
                    val enabled = ReaderExperiments.composeContent
                    Row(
                        Modifier.fillMaxWidth().toggleable(enabled, enabled = android.os.Build.VERSION.SDK_INT >= 35, role = Role.Switch) {
                            ReaderExperiments.composeContent = it
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Compose Content", style = MaterialTheme.typography.titleSmall)
                            Text("Use prepared EPUB pages in reading and overview this session on Android 15+. Continuous scrolling is unchanged.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(enabled, null, enabled = android.os.Build.VERSION.SDK_INT >= 35)
                    }
                    if (enabled) {
                        if (BuildConfig.DEBUG) io.github.fpqc.doxa.paginatedreader.RenderComparison.controls()
                        for ((label, style) in listOf(
                            "Slide" to null,
                            "Classic curl" to PageTurnStyle.IBOOKS,
                            "Rolling curl" to PageTurnStyle.PLAY_BOOKS,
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

package io.github.fpqc.doxa

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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
            ring.animateTo(1f, tween(2200, easing = LinearEasing))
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
            onDismissRequest = { showAgent = false },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Image(
                        painterResource(R.drawable.doxa_tan_agent),
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1.5f),
                    )
                    Text("Agent δ", Modifier.align(Alignment.CenterHorizontally),
                        style = MaterialTheme.typography.headlineSmall)
                    DemoAnimationSettings(demo)
                }
            },
            confirmButton = { TextButton({ showAgent = false }) { Text(stringResource(R.string.action_ok)) } },
        )
    }
    return {
        taps++
        if (taps == 10) {
            taps = 0
            showAgent = true
        }
    }
}

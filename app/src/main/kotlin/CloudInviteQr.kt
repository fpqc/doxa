package io.github.fpqc.doxa

import android.Manifest
import android.content.pm.PackageManager
import android.view.TextureView
import android.view.WindowManager
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Draw on whole pixels. No QR image is saved, shared or copied into accessibility text. */
@Composable
internal fun CloudInviteQr(
    code: CloudInviteCode,
    modifier: Modifier = Modifier,
    description: String = safeStringResource(R.string.cl_enroll_invitation_desc),
) {
    // All invite and reply codes share this renderer. Reserve the layout immediately,
    // but never paint a code during the transition to a secure dialog window.
    val codes = LocalCloudQrCount.current
    val window = (LocalView.current.parent as DialogWindowProvider).window
    DisposableEffect(codes) {
        codes.intValue++
        onDispose { codes.intValue-- }
    }
    var readyToDraw by remember(window) { mutableStateOf(false) }
    LaunchedEffect(window) {
        while (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0) {
            withFrameNanos { }
        }
        readyToDraw = true
    }
    Canvas(modifier.fillMaxWidth().aspectRatio(1f).semantics {
        contentDescription = description
    }) {
        if (!readyToDraw) return@Canvas
        drawRect(Color.White)
        val pitch = (size.minDimension / code.size).toInt().coerceAtLeast(1)
        val offset = (size.minDimension.toInt() - code.size * pitch) / 2
        for (y in 0 until code.size) {
            var x = 0
            while (x < code.size) {
                if (!code[x, y]) {
                    x++
                    continue
                }
                val start = x++
                while (x < code.size && code[x, y]) x++
                drawRect(Color.Black,
                    Offset((offset + start * pitch).toFloat(), (offset + y * pitch).toFloat()),
                    Size(((x - start) * pitch).toFloat(), pitch.toFloat()))
            }
        }
    }
}

@Composable
internal fun CloudJoinScanner(
    onScan: (ByteArray) -> Unit,
    onDismiss: () -> Unit,
    title: String = safeStringResource(R.string.cl_enroll_scan_invite),
    fullOwnerLink: Boolean = false,
    cameraHint: String = safeStringResource(R.string.cl_enroll_camera_invite),
) {
    val context = LocalContext.current
    var allowed by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var denied by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        denied = !it
    }
    var error by remember { mutableStateOf(false) }
    val deliver by rememberUpdatedState(onScan)
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(securePolicy = if (fullOwnerLink) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit),
        title = { Text(title) },
        text = {
            BoxWithConstraints {
                val viewport = maxHeight
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when {
                        !allowed -> Text(if (denied) {
                            safeStringResource(R.string.cl_enroll_camera_denied)
                        } else {
                            cameraHint
                        })
                        error -> Text(safeStringResource(R.string.cl_enroll_camera_failed))
                        else -> {
                            Text(safeStringResource(R.string.cl_enroll_camera_center))
                            val preview = remember(context) { TextureView(context) }
                            AndroidView({ preview }, Modifier.align(Alignment.CenterHorizontally)
                                .widthIn(max = viewport).fillMaxWidth().aspectRatio(1f))
                            LifecycleResumeEffect(preview) {
                                val scanner = CloudQrCamera(preview, { deliver(it) }, { error = true })
                                scanner.start()
                                onPauseOrDispose { scanner.close() }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                !allowed -> TextButton({ permission.launch(Manifest.permission.CAMERA) }) { Text(safeStringResource(R.string.cl_enroll_camera_allow)) }
                error -> TextButton({ error = false }) { Text(safeStringResource(R.string.cl_enroll_retry)) }
                else -> Unit
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(safeStringResource(R.string.cl_enroll_close)) } },
    )
}

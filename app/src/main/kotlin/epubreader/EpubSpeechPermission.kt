package io.github.fpqc.doxa.epubreader

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import io.github.fpqc.doxa.R
import kotlinx.coroutines.launch

/** Notification permission is optional. Resume the queued start after either system result. */
@Composable
internal fun rememberSpeechPermissionRequest(
    pending: PendingSpeechPermission,
    continuingSession: () -> Boolean,
): (() -> Unit) -> Unit {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val permission = Manifest.permission.POST_NOTIFICATIONS
    fun resumeStart() {
        scope.launch { lifecycle.withResumed { pending.complete() } }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        resumeStart()
    }
    if (pending.showRationale) {
        AlertDialog(
            onDismissRequest = pending::clear,
            title = { Text(stringResource(R.string.dialog_permission_required)) },
            text = { Text(stringResource(R.string.dialog_permission_notification_desc)) },
            confirmButton = {
                TextButton(onClick = {
                    pending.hideRationale()
                    launcher.launch(permission)
                }) { Text(stringResource(R.string.action_continue)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    pending.hideRationale()
                    resumeStart()
                }) { Text(stringResource(R.string.action_not_now)) }
            },
        )
    }
    return { start ->
        pending.request(
            canStart = continuingSession() ||
                ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED,
            rationale = { (context as? Activity)?.shouldShowRequestPermissionRationale(permission) == true },
            launch = { launcher.launch(permission) },
            start = start,
        )
    }
}

package io.github.fpqc.doxa

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.cloudlibrary.v4.HandoffPhase

@Composable
internal fun OwnerHandoffDialog(flow: OwnerHandoff, activity: Activity) {
    val review = flow.review
    var exclusive by remember(review) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = flow::close, title = { Text("Library sharing") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                flow.message?.let { Text(it) }
                if (flow.busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Checking the library…")
                } else if (review == null) {
                    Text("Review the server with your Owner key. Switching to personal SFTP pauses all shared access. Other users keep their data.")
                    Text("Only one owner device can write at a time in personal SFTP. If a transfer was interrupted, reconnect the last writer first.")
                } else {
                    with(review.device.binding) {
                        Text("$account@$host:$port$root")
                        Text("Server key · $fingerprint", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Revision " + review.revision + " · " + when (review.phase) {
                        HandoffPhase.SHARING -> "Sharing active"
                        HandoffPhase.WITHDRAWN -> "Sharing paused"
                        HandoffPhase.PERSONAL -> "Personal SFTP"
                    })
                    if (review.phase != HandoffPhase.PERSONAL) {
                        val devices = review.devices.groupBy { it.profileId }
                        for (user in review.users) {
                            Text(user.displayName + " · " + (if (user.isOwner) "Owner" else user.role) + " · " + user.status,
                                style = MaterialTheme.typography.titleSmall)
                            for (grant in devices[user.profileId].orEmpty()) {
                                Text(grant.label + (if (grant.revoked) " · Revoked" else "") + "\n" + grant.fingerprint,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (review.phase == HandoffPhase.SHARING && flow.personal) {
                        Text("Sharing has resumed. Verify this phone’s reading key to reconnect.")
                        Button(flow::reconnect, Modifier.fillMaxWidth()) { Text("Reconnect reading key") }
                    } else {
                        when (review.phase) {
                            HandoffPhase.SHARING -> Text("Pause access for all linked devices. Cloud Librarian stays installed until you approve its removal separately.")
                            HandoffPhase.WITHDRAWN -> {
                                Text("Removing Cloud Librarian affects the whole SSH account, including other libraries using this executable. The library and SSH keys stay in place.")
                                Text(review.gatePath, style = MaterialTheme.typography.bodySmall)
                                Text("Or resume sharing with the users and devices reviewed above. Revoked devices stay revoked.")
                            }
                            HandoffPhase.PERSONAL -> {
                                Text("Start a personal session on this phone, or reinstall Cloud Librarian to prepare for sharing. Reinstallation alone keeps sharing paused.")
                                Text(review.gatePath, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Row {
                            Checkbox(exclusive, { exclusive = it })
                            Text("I’ve stopped all other writers. No other device will write until I finish.")
                        }
                        @Composable fun action(step: WriterStep, title: String) {
                            OutlinedButton({ flow.perform(activity, step, exclusive) }, Modifier.fillMaxWidth(),
                                enabled = exclusive) { Text(title) }
                        }
                        when (review.phase) {
                            HandoffPhase.SHARING -> action(WriterStep.WITHDRAW, "Pause sharing")
                            HandoffPhase.WITHDRAWN -> {
                                action(WriterStep.UNINSTALL, "Remove Cloud Librarian")
                                action(WriterStep.REACTIVATE, "Resume sharing")
                            }
                            HandoffPhase.PERSONAL -> {
                                action(WriterStep.OPEN, "Start personal SFTP session")
                                if (review.revision % 2L == 0L) action(WriterStep.REINSTALL, "Reinstall Cloud Librarian")
                                else Text("An unfinished upload must be reconciled on the last writing phone.")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ flow.perform(activity, WriterStep.REVIEW, exclusive = false) }, enabled = !flow.busy) {
                Text(if (review == null) "Review server" else "Refresh")
            }
        },
        dismissButton = { TextButton(flow::close, enabled = !flow.busy) { Text("Close") } })
}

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
    CloudWindow(safeStringResource(R.string.cl_setup_sharing), flow::close) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            flow.message?.let { Text(it) }
            if (flow.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(safeStringResource(R.string.cl_setup_checking_library))
            } else if (review == null) {
                Text(safeStringResource(R.string.cl_setup_review_server_hint))
                Text(safeStringResource(R.string.cl_setup_one_owner))
            } else {
                with(review.device.binding) {
                    Text("$account@$host:$port$root")
                    Text(safeStringResource(R.string.cl_setup_server_fingerprint, fingerprint), style = MaterialTheme.typography.bodySmall)
                }
                val phase = when (review.phase) {
                    HandoffPhase.SHARING -> safeStringResource(R.string.cl_setup_active)
                    HandoffPhase.WITHDRAWN -> safeStringResource(R.string.cl_setup_paused)
                    HandoffPhase.PERSONAL -> safeStringResource(R.string.cl_setup_personal)
                }
                Text(safeStringResource(R.string.cl_setup_revision, review.revision.toString(), phase))
                if (review.phase != HandoffPhase.PERSONAL) {
                    val devices = review.devices.groupBy { it.profileId }
                    for (user in review.users) {
                        val permission = if (user.isOwner) safeStringResource(R.string.cl_setup_owner)
                            else ReaderRole.from(user.role).title
                        val status = when (user.status) {
                            "active" -> safeStringResource(R.string.cl_setup_status_active)
                            "pending" -> safeStringResource(R.string.cl_setup_status_pending)
                            "revoked" -> safeStringResource(R.string.cl_setup_status_revoked)
                            else -> user.status
                        }
                        Text(safeStringResource(R.string.cl_setup_person, user.displayName, permission, status),
                            style = MaterialTheme.typography.titleSmall)
                        for (grant in devices[user.profileId].orEmpty()) {
                            val label = if (grant.revoked) safeStringResource(R.string.cl_setup_revoked_device, grant.label)
                                else grant.label
                            Text(label + "\n" + grant.fingerprint,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (review.phase == HandoffPhase.SHARING && flow.personal) {
                    Text(safeStringResource(R.string.cl_setup_resumed))
                    Button(flow::reconnect, Modifier.fillMaxWidth()) { Text(safeStringResource(R.string.cl_setup_reconnect)) }
                } else {
                    when (review.phase) {
                        HandoffPhase.SHARING -> Text(safeStringResource(R.string.cl_setup_pause_hint))
                        HandoffPhase.WITHDRAWN -> {
                            Text(safeStringResource(R.string.cl_setup_uninstall_hint))
                            Text(review.gatePath, style = MaterialTheme.typography.bodySmall)
                            Text(safeStringResource(R.string.cl_setup_resume_hint))
                        }
                        HandoffPhase.PERSONAL -> {
                            Text(safeStringResource(R.string.cl_setup_restart_hint))
                            Text(review.gatePath, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Row {
                        Checkbox(exclusive, { exclusive = it })
                        Text(safeStringResource(R.string.cl_setup_stopped_writers))
                    }
                    @Composable fun action(step: WriterStep, title: String) {
                        OutlinedButton({ flow.perform(activity, step, exclusive) }, Modifier.fillMaxWidth(),
                            enabled = exclusive) { Text(title) }
                    }
                    when (review.phase) {
                        HandoffPhase.SHARING -> action(WriterStep.WITHDRAW, safeStringResource(R.string.cl_setup_pause))
                        HandoffPhase.WITHDRAWN -> {
                            action(WriterStep.UNINSTALL, safeStringResource(R.string.cl_setup_uninstall))
                            action(WriterStep.REACTIVATE, safeStringResource(R.string.cl_setup_resume))
                        }
                        HandoffPhase.PERSONAL -> {
                            action(WriterStep.OPEN, safeStringResource(R.string.cl_setup_start))
                            if (review.revision % 2L == 0L) action(WriterStep.REINSTALL, safeStringResource(R.string.cl_setup_reinstall))
                            else Text(safeStringResource(R.string.cl_setup_incomplete))
                        }
                    }
                }
            }
        }
        Button({ flow.perform(activity, WriterStep.REVIEW, exclusive = false) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            enabled = !flow.busy) {
            Text(safeStringResource(if (review == null) R.string.cl_setup_review else R.string.cl_setup_refresh))
        }
    }
}

package io.github.fpqc.doxa

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun ExternalCopyDialog(
    request: ExternalCopyPrompt,
    answer: (ExternalCopyPrompt, Boolean, Boolean) -> Unit,
) {
    var rememberChoice by remember(request) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { answer(request, true, false) },
        title = { Text(stringResource(R.string.external_file_prompt_title)) },
        text = {
            Column {
                Text(stringResource(R.string.external_file_prompt_desc))
                Row(
                    Modifier.toggleable(rememberChoice, role = Role.Checkbox) { rememberChoice = it }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = rememberChoice, onCheckedChange = null)
                    Text(stringResource(R.string.external_file_dont_ask), Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { answer(request, true, rememberChoice) }) {
                Text(stringResource(R.string.external_file_keep))
            }
        },
        dismissButton = {
            TextButton(onClick = { answer(request, false, rememberChoice) }) {
                Text(stringResource(R.string.external_file_delete))
            }
        },
    )
}

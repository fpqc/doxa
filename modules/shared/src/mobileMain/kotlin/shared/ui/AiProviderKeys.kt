package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.github.fpqc.doxa.shared.AiKeySaveResult
import io.github.fpqc.doxa.shared.aiKeySaveErrorMessage
import io.github.fpqc.doxa.shared.normalizeAiKeyEntry

/** Held only while the confirmation dialog is open. Never persist the draft. */
internal class AiKeyDraft {
    var value by mutableStateOf("")
    var confirming by mutableStateOf(false)
        private set

    fun request() { confirming = value.isNotBlank() }
    fun cancel() { confirming = false }

    fun confirm(provider: String, save: (String, String) -> AiKeySaveResult): AiKeySaveResult? {
        if (!confirming) return null
        val entry = value
        confirming = false
        value = ""
        val validation = normalizeAiKeyEntry(entry)
        return if (validation.isSaved) save(provider, entry) else validation
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun androidx.compose.foundation.layout.ColumnScope.AiProviderKeys(
    maskedKeys: Map<String, String>,
    strings: SharedAiSettingsStrings,
    onSaveKey: (provider: String, key: String) -> AiKeySaveResult,
    onDeleteKey: (provider: String) -> Unit,
) {
    var selectedProvider by remember { mutableStateOf("gemini") }
    var providerMenuExpanded by remember { mutableStateOf(false) }
    val draft = remember { AiKeyDraft() }
    var providerToDelete by remember { mutableStateOf<String?>(null) }
    var keyBanner by remember { mutableStateOf<SharedAiSettingsBanner?>(null) }

    fun reportKeySave(result: AiKeySaveResult) {
        strings.onSaveKeyResult(result)
        keyBanner = when (result) {
            is AiKeySaveResult.Saved ->
                SharedAiSettingsBanner.Success("${strings.providerLabels[selectedProvider].orEmpty()} ${strings.keySavedMessage}")
            is AiKeySaveResult.Invalid ->
                SharedAiSettingsBanner.Error(aiKeySaveErrorMessage(result.reason))
            is AiKeySaveResult.Failed ->
                SharedAiSettingsBanner.Error(aiKeySaveErrorMessage(result.reason))
        }
    }

    Text(strings.savedKeys, style = MaterialTheme.typography.titleMedium)
    // Providers come from the host's labels so new key types (e.g. Fish)
    // appear without screen changes.
    strings.providerLabels.keys.toList().forEach { provider ->
        SharedSavedAiKeyRow(
            label = strings.providerLabels.getValue(provider),
            maskedKey = maskedKeys[provider].orEmpty(),
            noKeySaved = strings.noKeySaved,
            deleteDescription = strings.deleteKeyDescription(strings.providerLabels.getValue(provider)),
            onDelete = { providerToDelete = provider },
        )
    }

    // Save/delete outcome banner. Persistent (not a transient snackbar)
    // so a failure stays readable while the user fixes the input.
    keyBanner?.let { banner ->
        SharedAiSettingsBannerRow(banner) { keyBanner = null }
    }

    HorizontalDivider()
    Text(strings.addOrReplaceKey, style = MaterialTheme.typography.titleMedium)
    SharedExposedDropdownMenuField(
        expanded = providerMenuExpanded,
        onExpandedChange = { providerMenuExpanded = it },
        modifier = Modifier.fillMaxWidth(),
        field = {
            OutlinedTextField(
                value = strings.providerLabels[selectedProvider].orEmpty(),
                onValueChange = {},
                readOnly = true,
                label = { Text(strings.providerLabel) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = providerMenuExpanded) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        strings.providerLabels.keys.toList().forEach { provider ->
            DropdownMenuItem(
                text = { Text(strings.providerLabels[provider].orEmpty()) },
                onClick = {
                    selectedProvider = provider
                    providerMenuExpanded = false
                },
                trailingIcon = if (provider == selectedProvider) {
                    { Icon(Icons.Default.Check, contentDescription = null) }
                } else null,
            )
        }
    }
    OutlinedTextField(
        value = draft.value,
        onValueChange = { draft.value = it },
        readOnly = draft.confirming,
        label = { Text(strings.apiKeyLabel) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = draft::request,
        enabled = draft.value.isNotBlank(),
        modifier = Modifier.align(Alignment.End),
    ) { Text(strings.saveKey) }

    if (draft.confirming) {
        val providerLabel = strings.providerLabels[selectedProvider].orEmpty()
        AlertDialog(
            onDismissRequest = draft::cancel,
            title = { Text(strings.saveDialogTitle(providerLabel)) },
            text = { Text(strings.saveDialogDescription) },
            confirmButton = {
                TextButton(onClick = {
                    draft.confirm(selectedProvider, onSaveKey)?.let(::reportKeySave)
                }) { Text(strings.saveAction) }
            },
            dismissButton = { TextButton(onClick = draft::cancel) { Text(strings.cancelAction) } },
        )
    }
    providerToDelete?.let { provider ->
        val providerLabel = strings.providerLabels[provider].orEmpty()
        AlertDialog(
            onDismissRequest = { providerToDelete = null },
            title = { Text(strings.deleteDialogTitle(providerLabel)) },
            text = { Text(strings.deleteDialogDescription) },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteKey(provider)
                    providerToDelete = null
                    keyBanner = SharedAiSettingsBanner.Success("${strings.providerLabels[provider].orEmpty()} key removed.")
                }) { Text(strings.deleteAction) }
            },
            dismissButton = { TextButton(onClick = { providerToDelete = null }) { Text(strings.cancelAction) } },
        )
    }
}

/** Outcome of a key save/delete, rendered as a persistent banner. */
internal sealed interface SharedAiSettingsBanner {
    val message: String

    data class Success(override val message: String) : SharedAiSettingsBanner
    data class Error(override val message: String) : SharedAiSettingsBanner
}

@Composable
private fun SharedAiSettingsBannerRow(
    banner: SharedAiSettingsBanner,
    onDismiss: () -> Unit,
) {
    val isError = banner is SharedAiSettingsBanner.Error
    Surface(
        color = if (isError) MaterialTheme.colorScheme.errorContainer
        else MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(
                start = SharedSpacing.Md,
                top = SharedSpacing.Sm,
                bottom = SharedSpacing.Sm,
                end = SharedSpacing.Xs,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = banner.message,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) MaterialTheme.colorScheme.onErrorContainer
                else MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            // No explicit size: IconButton's 48dp touch target is the minimum, and the 32dp
            // modifier made the dismiss action the smallest hit area on the screen.
            IconButton(onClick = onDismiss) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Dismiss",
                    tint = if (isError) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun SharedSavedAiKeyRow(
    label: String,
    maskedKey: String,
    noKeySaved: String,
    deleteDescription: String,
    onDelete: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = { Text(maskedKey.ifBlank { noKeySaved }) },
        trailingContent = {
            IconButton(onClick = onDelete, enabled = maskedKey.isNotBlank()) {
                Icon(Icons.Default.Delete, contentDescription = deleteDescription)
            }
        },
    )
}

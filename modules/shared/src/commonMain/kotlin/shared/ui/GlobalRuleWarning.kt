package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role

class GlobalRuleWarning(initial: Boolean = true, private val persist: (Boolean) -> Unit = {}) {
    var enabled by mutableStateOf(initial)
        private set

    fun update(value: Boolean) {
        enabled = value
        persist(value)
    }
}

val LocalGlobalRuleWarning = staticCompositionLocalOf<GlobalRuleWarning?> { null }

@Composable
internal fun globalWarning() = LocalGlobalRuleWarning.current ?: remember { GlobalRuleWarning() }

@Composable
internal fun RuleWarningSetting(warning: GlobalRuleWarning) {
    ListItem(
        headlineContent = { Text(readerString("replacement_warn", "Warn before saving global rules")) },
        trailingContent = { Switch(warning.enabled, warning::update) },
    )
}

// Delay the save and draft dismissal together. Cancel leaves the editor intact.
@Composable
internal fun confirmGlobalRule(warning: GlobalRuleWarning): (() -> Unit) -> Unit {
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    pending?.let { save ->
        var skip by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(readerString("replacement_global_confirm", "Save for every book?")) },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text(readerString("replacement_global_warning",
                        "Changes here affect every book. Use local rules for names or wording specific to one title."))
                    Row(
                        Modifier.fillMaxWidth().toggleable(skip, role = Role.Checkbox) { skip = it },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(skip, null)
                        Text(readerString("replacement_dont_warn", "Don't warn me again"))
                    }
                }
            },
            confirmButton = {
                TextButton({
                    pending = null
                    if (skip) warning.update(false)
                    save()
                }) { Text(readerString("action_save", "Save")) }
            },
            dismissButton = {
                TextButton({ pending = null }) { Text(readerString("action_cancel", "Cancel")) }
            },
        )
    }
    return { save -> if (warning.enabled) pending = save else save() }
}

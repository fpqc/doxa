package io.github.fpqc.doxa.epubreader

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Scope selects what the controls edit. It never changes what the reader displays. */
internal class StyleEditor(private val context: Context, private val id: String?) {
    private val store = BookStyles(context)
    private var book by mutableStateOf(store.base(id))
    var overrides by mutableStateOf(store.overrides())
        private set
    var global by mutableStateOf(id == null)
        private set
    var notice by mutableIntStateOf(0)
        private set
    private var localTheme by mutableStateOf(store.localThemeFields(id))
    val hasLocalTheme get() = localTheme.isNotEmpty()
    private var saved = draft()
    var format by mutableStateOf(textDraft())
        private set
    var theme by mutableStateOf(themeDraft())
        private set

    private fun textDraft() = EpubReaderFormatState(context, id.orEmpty(), !global, saved.text)
    private fun themeDraft() = EpubTheme(context, id.orEmpty(), global, saved)
    fun snapshot() = BookStyle(format.snapshot(), theme.id, theme.textureTransparency)
    private fun draft(): BookStyle {
        if (!global) return book
        val defaults = store.base(null)
        return book.overlay(overrides).copy(themeId = defaults.themeId, transparency = defaults.transparency)
    }

    val displayed by derivedStateOf {
        val current = snapshot()
        if (!global) current.overlay(overrides)
        else current.copy(
            themeId = if (StyleField.Theme in localTheme) book.themeId else current.themeId,
            transparency = if (StyleField.Transparency in localTheme) book.transparency else current.transparency,
        )
    }

    fun inheritTheme() {
        if (global || id == null) return
        flush()
        store.inheritTheme(id)
        localTheme = emptySet()
        book = store.base(id)
        refresh()
    }

    private fun refresh() {
        saved = draft()
        format = textDraft()
        theme = themeDraft()
    }

    fun flush() {
        val next = snapshot()
        if (next == saved) return
        val fields = StyleField.entries.filter { next.value(it) != saved.value(it) }
        if (global) {
            if (fields.any { it.tab == FormatTab.Themes }) {
                store.saveThemeDefaults(next, fields)
                book = store.base(id)
            }
            val updates = fields.filterNot { it.tab == FormatTab.Themes }.associateWith(next::value)
            store.setOverrides(updates)
            overrides = overrides + updates
        } else {
            store.saveLocal(requireNotNull(id), next, fields)
            book = next
            if (fields.any { it.tab == FormatTab.Themes }) localTheme = store.localThemeFields(id)
            if (fields.any { it in overrides }) notice++
        }
        saved = next
    }

    fun editGlobal(enabled: Boolean) {
        if (global == enabled || id == null) return
        flush()
        global = enabled
        refresh()
    }

    fun pin(field: StyleField) {
        require(field.tab != FormatTab.Themes)
        flush()
        val value = saved.value(field)
        store.setOverrides(mapOf(field to value))
        overrides = overrides + (field to value)
    }

    fun clear(fields: Collection<StyleField>) {
        flush()
        store.setOverrides(fields.associateWith { null })
        overrides = overrides - fields.toSet()
        refresh()
    }
}

@Composable
internal fun rememberStyleEditor(id: String?): StyleEditor {
    val context = LocalContext.current
    val editor = remember(context, id) { StyleEditor(context, id) }
    LaunchedEffect(editor) { snapshotFlow(editor::snapshot).collect { editor.flush() } }
    DisposableEffect(editor) { onDispose { editor.flush() } }
    LaunchedEffect(editor) {
        snapshotFlow { editor.notice }.collectLatest {
            if (it > 0) {
                delay(350)
                Toast.makeText(context, R.string.style_masked_edit, Toast.LENGTH_SHORT).show()
            }
        }
    }
    return editor
}

internal val LocalStyleEditor = staticCompositionLocalOf<StyleEditor?> { null }

@Composable
internal fun OverrideMarker(field: StyleField) {
    val editor = LocalStyleEditor.current ?: return
    if (field !in editor.overrides) return
    val name = stringResource(field.label)
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp))
        .padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.style_overridden, name), Modifier.weight(1f),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        TextButton({ editor.clear(listOf(field)) }) { Text(stringResource(R.string.style_clear)) }
    }
}

@Composable
internal fun OverrideOptions(editor: StyleEditor, tab: FormatTab) {
    val fields = StyleField.entries.filter { it.tab == tab }
    var open by remember(tab) { mutableStateOf(false) }
    TextButton({ open = true }) {
        Text(stringResource(R.string.style_manage, fields.count { it in editor.overrides }))
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.style_global_overrides)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.style_scope_help))
                fields.forEach { field ->
                    val active = field in editor.overrides
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(active, role = Role.Checkbox) {
                        if (it) editor.pin(field) else editor.clear(listOf(field))
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(active, null)
                        Text(stringResource(field.label), Modifier.padding(start = 10.dp))
                    }
                }
            }
        },
        dismissButton = { TextButton({ editor.clear(fields); open = false }) {
            Text(stringResource(R.string.style_clear_tab))
        } },
        confirmButton = { TextButton({ open = false }) { Text(stringResource(R.string.action_done)) } },
    )
}

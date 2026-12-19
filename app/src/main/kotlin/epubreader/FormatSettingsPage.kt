package io.github.fpqc.doxa.epubreader

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.data.CustomFontEntity
import io.github.fpqc.doxa.shared.SharedSettingsDestination

internal fun formatBookId(stableId: String?, fileName: String, title: String): String =
    stableId ?: if (fileName.length > 20) fileName else getBookIdForPrefs(title)

@Composable
internal fun FormatSettingsPage(
    destination: SharedSettingsDestination,
    bookId: String?,
    title: String?,
    fonts: List<CustomFontEntity>,
    importFonts: (List<Uri>) -> Unit,
) {
    val tab = when (destination) {
        SharedSettingsDestination.CHARACTER -> FormatTab.Character
        SharedSettingsDestination.PARAGRAPH -> FormatTab.Paragraph
        SharedSettingsDestination.READING_THEMES -> FormatTab.Themes
        else -> return
    }
    val context = LocalContext.current
    val globalOnly = bookId == null
    val id = bookId.orEmpty()
    var format by rememberEpubReaderFormatState(context, id, globalOnly)
    val theme = remember(context, bookId) { EpubTheme(context, id, globalOnly) }
    var pickingFont by remember { mutableStateOf(false) }
    val local = if (tab == FormatTab.Themes) theme.local else format.isLocal
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (globalOnly) Text(stringResource(R.string.format_global), Modifier.weight(1f))
            else {
                ScopePicker(local, R.string.format_local, R.string.format_global) {
                    if (tab == FormatTab.Themes) theme.useLocal(it) else format = format.switchTo(it)
                }
                Text(if (local) title.orEmpty() else "", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (tab != FormatTab.Themes) {
                TextButton({ format.reset(tab) }) { Text(stringResource(R.string.action_reset)) }
            }
        }
        if (tab == FormatTab.Themes) {
            // Bound the theme grid inside the Settings page's scrolling column.
            Box(Modifier.fillMaxWidth().heightIn(max = 580.dp)) { theme.Panel() }
        } else {
            FormatSection(tab, theme, format, fonts, true, { pickingFont = true }, {})
        }
    }
    if (pickingFont) EpubFontPicker(format, fonts, importFonts) { pickingFont = false }
}

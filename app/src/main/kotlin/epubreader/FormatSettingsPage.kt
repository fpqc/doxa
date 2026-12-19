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
    val styles = rememberStyleEditor(bookId)
    var pickingFont by remember { mutableStateOf(false) }
    val local = !styles.global
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (bookId == null) Text(stringResource(R.string.style_global_overrides), Modifier.weight(1f))
            else {
                ScopePicker(local, R.string.style_this_book, R.string.style_global_overrides) {
                    styles.editGlobal(!it)
                }
                Text(if (local) title.orEmpty() else "", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (local && tab != FormatTab.Themes) {
                TextButton({ styles.format.reset(tab) }) { Text(stringResource(R.string.action_reset)) }
            }
        }
        if (!local) OverrideOptions(styles, tab)
        CompositionLocalProvider(LocalStyleEditor provides styles) {
            if (tab == FormatTab.Themes) {
                OverrideMarker(StyleField.Theme)
                OverrideMarker(StyleField.Transparency)
                Box(Modifier.fillMaxWidth().heightIn(max = 580.dp)) { styles.theme.Panel() }
            } else {
                FormatSection(tab, styles.theme, styles.format, fonts, true, { pickingFont = true }, {})
            }
        }
    }
    if (pickingFont) EpubFontPicker(styles.format, fonts, importFonts) { pickingFont = false }
}

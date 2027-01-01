package io.github.fpqc.doxa.epubreader

import android.net.Uri
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.data.CustomFontEntity

@Composable
internal fun EpubFormatPanel(
    styles: StyleEditor,
    styleActions: @Composable () -> Unit,
    place: Place,
    visible: Boolean,
    customFonts: List<CustomFontEntity>,
    isTwoPageSpread: Boolean,
    paginated: Boolean,
    openFonts: () -> Unit,
    onClose: () -> Unit,
) {
    var showWarning by remember(styles) { mutableStateOf(false) }
    if (visible) FormatDrawer(
        place = place,
        local = { !styles.global },
        changeLocal = { _, local -> styles.editGlobal(!local) },
        reset = { styles.format.reset(it) },
        dismiss = onClose,
        styleEditor = styles,
        actions = styleActions,
    ) { tab ->
        androidx.compose.runtime.CompositionLocalProvider(LocalStyleEditor provides styles) {
            FormatSection(tab, styles.theme, styles.format, customFonts, isTwoPageSpread, openFonts) {
                if (paginated) showWarning = true
            }
        }
    }
    if (showWarning) {
        val dismiss = { showWarning = false }
        AlertDialog(
            onDismissRequest = dismiss,
            icon = { Icon(Icons.Default.Info, contentDescription = null) },
            title = { Text(stringResource(R.string.dialog_justified_text_limitation)) },
            text = { Text(stringResource(R.string.dialog_justified_text_limitation_desc)) },
            confirmButton = {
                TextButton(onClick = dismiss) { Text(stringResource(R.string.action_i_understand)) }
            },
        )
    }
}

@Composable
internal fun FormatSection(
    tab: FormatTab,
    theme: EpubTheme,
    format: EpubReaderFormatState,
    customFonts: List<CustomFontEntity>,
    isTwoPageSpread: Boolean,
    openFonts: () -> Unit,
    warnJustify: () -> Unit,
) {
    if (tab == FormatTab.Themes) {
        theme.ThemeChoices(LocalStyleEditor.current)
    } else ReaderTextFormatPanel(
        tab = tab,
        currentFontSize = format.currentFontSizeEm,
        onFontSizeChange = { format.currentFontSizeEm = it },
        currentLineHeight = format.currentLineHeight,
        onLineHeightChange = { format.currentLineHeight = it },
        currentParagraphGap = format.currentParagraphGap,
        onParagraphGapChange = { format.currentParagraphGap = it },
        currentImageSize = format.currentImageSize,
        onImageSizeChange = { format.currentImageSize = it },
        currentHorizontalMargin = format.currentHorizontalMargin,
        onHorizontalMarginChange = { format.currentHorizontalMargin = it },
        currentVerticalMargin = format.currentVerticalMargin,
        onVerticalMarginChange = { format.currentVerticalMargin = it },
        currentSpreadGapDp = format.currentSpreadGapDp,
        onSpreadGapChange = { format.currentSpreadGapDp = it },
        isTwoPageSpread = isTwoPageSpread,
        currentFont = format.currentFontFamily,
        currentFontWeight = format.currentFontWeight,
        onFontWeightChange = { format.currentFontWeight = it },
        currentLetterSpacing = format.currentLetterSpacing,
        onLetterSpacingChange = { format.currentLetterSpacing = it },
        previewFontFamily = format.activeFontFamily,
        currentCustomFontName = if (format.currentCustomFontPath != null) {
            customFonts.find { it.path == format.currentCustomFontPath }?.displayName ?: stringResource(R.string.custom_font_fallback)
        } else null,
        onFontOptionClick = openFonts,
        currentTextAlign = format.currentTextAlign,
        onTextAlignChange = { newAlign ->
            format.currentTextAlign = newAlign
            if (newAlign == ReaderTextAlign.JUSTIFY) {
                warnJustify()
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EpubFontPicker(
    format: EpubReaderFormatState,
    customFonts: List<CustomFontEntity>,
    onImportFonts: (List<Uri>) -> Unit,
    dismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = dismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = { WindowInsets.navigationBars },
    ) {
        FontSelectionSheetContent(
            currentFont = format.currentFontFamily,
            currentCustomFontPath = format.currentCustomFontPath,
            onFontSelected = format::selectFont,
            customFonts = customFonts,
            onImportFonts = onImportFonts,
            onDismiss = dismiss,
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
internal fun EpubTheme.ThemeChoices(editor: StyleEditor?) {
    when {
        editor == null -> Panel()
        editor.global -> Panel {
            Text(stringResource(R.string.style_theme_help), style = MaterialTheme.typography.bodyMedium)
        }
        editor.hasLocalTheme -> Panel {
            TextButton(onClick = editor::inheritTheme) { Text(stringResource(R.string.style_inherit_theme)) }
        }
        else -> Panel()
    }
}

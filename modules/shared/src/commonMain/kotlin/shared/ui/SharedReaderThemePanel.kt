package io.github.fpqc.doxa.shared.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.LocalEInkDisplay
import io.github.fpqc.doxa.shared.ReaderTheme
import io.github.fpqc.doxa.shared.pdf.PdfReverseColorMode
import io.github.fpqc.doxa.shared.toEInkGrey
import kotlin.math.roundToInt

internal fun saveThemeChoice(
    existing: List<ReaderTheme>,
    theme: ReaderTheme,
    copyLabel: String?,
): Pair<List<ReaderTheme>, String> {
    val original = existing.find { it.id == theme.id }
    if (original == null) return (existing + theme) to theme.id
    if (copyLabel == null) return existing.map { if (it.id == theme.id) theme else it } to theme.id
    val copy = theme.copy(
        id = nextReaderCustomThemeId(existing),
        name = if (theme.name == original.name) "${theme.name} ($copyLabel)" else theme.name,
    )
    return (existing + copy) to copy.id
}

data class SharedReaderThemePanelLabels(
    val title: String,
    val solidColors: String,
    val textured: String,
    val textureTransparency: String,
    val preserveImageColors: String,
    val preserveImageColorsDescription: String,
    val presets: String,
    val myThemes: String,
    val newTheme: String,
    val noCustomThemes: String,
    val edit: String,
    val delete: String,
    val preview: String,
    val reverseColors: String = "Reverse colors",
    val reverseColorsDescription: String = "Choose how PDF colors are inverted",
    val reverseRgb: String = "Invert colors",
    val reverseLightness: String = "Invert lightness",
    val reverseLumaSrgb: String = "Invert luma (sRGB linear)",
    val reverseLumaSymmetric: String = "Invert luma (symmetric)",
)

data class SharedReaderThemeModeLabels(
    val global: String = "Global Theme",
    val local: String = "Local Theme",
    val globalDescription: String = "Applies to all files",
    val localDescription: String = "Saved for this file",
    val selectMode: String = "Select theme mode",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedReaderThemePanel(
    isVisible: Boolean,
    currentThemeId: String,
    excludeImages: Boolean = false,
    onExcludeImagesChange: (Boolean) -> Unit = {},
    showExcludeImagesOption: Boolean = false,
    reverseColorMode: PdfReverseColorMode = PdfReverseColorMode.RGB,
    onReverseColorModeChange: (PdfReverseColorMode) -> Unit = {},
    showReverseColorOption: Boolean = false,
    customThemes: List<ReaderTheme>,
    builtInThemes: List<ReaderTheme>,
    globalTextureTransparency: Float,
    onGlobalTextureTransparencyChange: (Float) -> Unit,
    onThemeSelected: (String) -> Unit,
    onCustomThemesUpdated: (List<ReaderTheme>) -> Unit,
    onDismiss: () -> Unit,
    labels: SharedReaderThemePanelLabels,
    texturePreview: @Composable (textureId: String, alpha: Float, modifier: Modifier) -> Unit,
    builderContent: @Composable (
        initialTheme: ReaderTheme?,
        isTexturedMode: Boolean,
        globalTextureAlpha: Float,
        onSave: (ReaderTheme) -> Unit,
        onCancel: () -> Unit,
    ) -> Unit,
    isLocalMode: Boolean = false,
    onLocalModeChange: (Boolean) -> Unit = {},
    modeLabels: SharedReaderThemeModeLabels = SharedReaderThemeModeLabels(),
    embedded: Boolean = false,
    gridHeader: (@Composable () -> Unit)? = null,
    editCopyLabel: String? = null,
) {
    if (!isVisible) return
    // A texture is dithering on a mono panel, so the whole textured half of this panel is
    // withheld rather than offered and then ignored. Nothing is written: the saved theme
    // keeps its texture for when the display profile is switched off again.
    val eInk = LocalEInkDisplay.current.enabled
    var showBuilder by remember { mutableStateOf(false) }
    var builderIsTextured by remember { mutableStateOf(false) }
    var editingTheme by remember { mutableStateOf<ReaderTheme?>(null) }
    var selectedTabIndex by remember(currentThemeId, builtInThemes, customThemes, eInk) {
        mutableIntStateOf(if (!eInk && (builtInThemes + customThemes).any {
            it.id == currentThemeId && it.textureId != null
        }) 1 else 0)
    }
    ThemeContainer(embedded, onDismiss) {
        AnimatedContent(targetState = showBuilder, label = "ThemePanelTransition") { isBuilding ->
            if (isBuilding) {
                builderContent(
                    editingTheme,
                    builderIsTextured,
                    1f - globalTextureTransparency,
                    { newTheme ->
                        val (updated, selected) = saveThemeChoice(customThemes, newTheme, editCopyLabel)
                        onCustomThemesUpdated(updated)
                        onThemeSelected(selected)
                        showBuilder = false
                        editingTheme = null
                    },
                    {
                        showBuilder = false
                        editingTheme = null
                    },
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(if (embedded) 1f else 0.85f)
                        .padding(horizontal = 16.dp),
                ) {
                    ThemeScopeHeader(labels, isLocalMode, onLocalModeChange, modeLabels, embedded)
                    ThemeTextureOptions(globalTextureTransparency, onGlobalTextureTransparencyChange, labels, eInk, selectedTabIndex, { selectedTabIndex = it })
                    val activeBuiltIns = remember(builtInThemes, selectedTabIndex) {
                        builtInThemes.filter { (it.textureId == null) == (selectedTabIndex == 0) }
                    }
                    val activeCustom = remember(customThemes, selectedTabIndex) {
                        customThemes.filter { (it.textureId == null) == (selectedTabIndex == 0) }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (gridHeader != null) item(span = { GridItemSpan(maxLineSpan) }) {
                            Column { gridHeader() }
                        }
                        pdfThemeOptions(currentThemeId, excludeImages, onExcludeImagesChange, showExcludeImagesOption, reverseColorMode, onReverseColorModeChange, showReverseColorOption, labels)
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(labels.presets, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                        items(activeBuiltIns, key = { it.id }) { theme ->
                            SharedReaderThemeGridItem(
                                theme, currentThemeId, 1f - globalTextureTransparency,
                                onThemeSelected, null, null, labels, texturePreview,
                            )
                        }
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(labels.myThemes, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                IconButton(onClick = {
                                    editingTheme = null
                                    builderIsTextured = selectedTabIndex == 1
                                    showBuilder = true
                                }) {
                                    Icon(Icons.Default.Add, labels.newTheme, tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        if (activeCustom.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text(labels.noCustomThemes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            items(activeCustom, key = { it.id }) { theme ->
                                SharedReaderThemeGridItem(
                                    theme, currentThemeId, 1f - globalTextureTransparency,
                                    onThemeSelected,
                                    {
                                        editingTheme = it
                                        builderIsTextured = selectedTabIndex == 1
                                        showBuilder = true
                                    },
                                    if (editCopyLabel != null) null else { deleting ->
                                        onCustomThemesUpdated(customThemes.filter { it.id != deleting.id })
                                        if (currentThemeId == deleting.id) onThemeSelected("system")
                                    },
                                    if (editCopyLabel == null) labels else labels.copy(edit = editCopyLabel), texturePreview,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeScopeHeader(
    labels: SharedReaderThemePanelLabels,
    isLocalMode: Boolean,
    onLocalModeChange: (Boolean) -> Unit,
    modeLabels: SharedReaderThemeModeLabels,
    embedded: Boolean,
) {
    if (!embedded) Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            labels.title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 16.dp, top = 8.dp),
        )
    }
    if (!embedded) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box {
            var showModeMenu by remember { mutableStateOf(false) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { showModeMenu = true }.padding(4.dp)
            ) {
                Text(
                    if (isLocalMode) modeLabels.local else modeLabels.global,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    Icons.Default.ArrowDropDown,
                    contentDescription = modeLabels.selectMode,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
            SharedDropdownMenu(expanded = showModeMenu, onDismissRequest = { showModeMenu = false }) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(modeLabels.global, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            Text(
                                modeLabels.globalDescription,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    onClick = { onLocalModeChange(false); showModeMenu = false },
                    trailingIcon = { if (!isLocalMode) Icon(Icons.Default.Check, contentDescription = null) }
                )
                HorizontalDivider()
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(modeLabels.local, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                            Text(
                                modeLabels.localDescription,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    onClick = { onLocalModeChange(true); showModeMenu = false },
                    trailingIcon = { if (isLocalMode) Icon(Icons.Default.Check, contentDescription = null) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeTextureOptions(
    globalTextureTransparency: Float,
    onGlobalTextureTransparencyChange: (Float) -> Unit,
    labels: SharedReaderThemePanelLabels,
    eInk: Boolean,
    selectedTabIndex: Int,
    selectTab: (Int) -> Unit,
) {
    Spacer(Modifier.height(8.dp))
    if (!eInk) {
        TabRow(selectedTabIndex = selectedTabIndex, containerColor = Color.Transparent, divider = {}) {
            Tab(selectedTabIndex == 0, { selectTab(0) }) {
                Text(labels.solidColors, modifier = Modifier.padding(12.dp))
            }
            Tab(selectedTabIndex == 1, { selectTab(1) }) {
                Text(labels.textured, modifier = Modifier.padding(12.dp))
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    if (selectedTabIndex == 1) {
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(labels.textureTransparency, style = MaterialTheme.typography.labelMedium)
                Text(
                    "${(globalTextureTransparency * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = globalTextureTransparency,
                onValueChange = onGlobalTextureTransparencyChange,
                valueRange = 0f..1f,
            )
        }
    }
}

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.pdfThemeOptions(
    currentThemeId: String,
    excludeImages: Boolean,
    onExcludeImagesChange: (Boolean) -> Unit,
    showExcludeImagesOption: Boolean,
    reverseColorMode: PdfReverseColorMode,
    onReverseColorModeChange: (PdfReverseColorMode) -> Unit,
    showReverseColorOption: Boolean,
    labels: SharedReaderThemePanelLabels,
) {
    if (showReverseColorOption && currentThemeId == "reverse") {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(labels.reverseColors, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    labels.reverseColorsDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                )
                val modes = listOf(
                    PdfReverseColorMode.RGB to labels.reverseRgb,
                    PdfReverseColorMode.LIGHTNESS to labels.reverseLightness,
                    PdfReverseColorMode.LUMA_SRGB_LINEAR to labels.reverseLumaSrgb,
                    PdfReverseColorMode.LUMA_SYMMETRIC to labels.reverseLumaSymmetric,
                )
                modes.chunked(2).forEach { rowModes ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowModes.forEach { (mode, label) ->
                            FilterChip(
                                selected = reverseColorMode == mode,
                                onClick = { onReverseColorModeChange(mode) },
                                label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (rowModes.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
    if (showExcludeImagesOption) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(labels.preserveImageColors, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text(labels.preserveImageColorsDescription, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
                Switch(excludeImages, onExcludeImagesChange)
            }
        }
    }
}

@Composable
private fun SharedReaderThemeGridItem(
    theme: ReaderTheme,
    currentThemeId: String,
    textureAlpha: Float,
    onThemeSelected: (String) -> Unit,
    onEdit: ((ReaderTheme) -> Unit)?,
    onDelete: ((ReaderTheme) -> Unit)?,
    labels: SharedReaderThemePanelLabels,
    texturePreview: @Composable (String, Float, Modifier) -> Unit,
) {
    val selected = currentThemeId == theme.id
    // The swatch promises what the page will look like. On a mono panel that is the grey
    // the theme maps to, so showing the saved hue would be a lie the panel cannot deliver.
    val eInk = LocalEInkDisplay.current.monochromeContent
    val background = if (theme.id == "system") MaterialTheme.colorScheme.surfaceVariant else theme.backgroundColor.let { if (eInk) it.toEInkGrey() else it }
    val foreground = if (theme.id == "system") MaterialTheme.colorScheme.onSurfaceVariant else theme.textColor.let { if (eInk) it.toEInkGrey() else it }
    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(56.dp)
                .background(background, CircleShape)
                .clip(CircleShape)
                .border(if (selected) 3.dp else 1.dp, border, CircleShape)
                .clickable { onThemeSelected(theme.id) },
            contentAlignment = Alignment.Center,
        ) {
            if (!eInk) theme.textureId?.let { texturePreview(it, textureAlpha, Modifier.matchParentSize()) }
            Text(labels.preview, color = foreground, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            theme.name,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable { onThemeSelected(theme.id) },
        )
        if (theme.isCustom && onEdit != null) {
            Spacer(Modifier.height(6.dp))
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Edit, labels.edit, Modifier.size(28.dp).clip(CircleShape).clickable { onEdit(theme) }.padding(6.dp), tint = MaterialTheme.colorScheme.primary)
                    if (onDelete != null) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.Delete, labels.delete, Modifier.size(28.dp).clip(CircleShape).clickable { onDelete(theme) }.padding(6.dp), tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeContainer(embedded: Boolean, dismiss: () -> Unit, content: @Composable () -> Unit) {
    if (embedded) content() else ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = { WindowInsets.navigationBars },
    ) { content() }
}

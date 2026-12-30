package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.RenderMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.window.DialogWindowProvider
import io.github.fpqc.doxa.shared.ui.*

internal data class ReaderAction(
    val key: Control,
    val label: String,
    val icon: ImageVector,
    val value: String? = null,
    val enabled: Boolean = true,
    val checked: Boolean? = null,
    val active: Boolean = checked == true,
    val hold: (() -> Unit)? = null,
    val holdLabel: Int = R.string.menu_tts_settings,
    val needsModeSwitch: Boolean = false,
    val click: () -> Unit,
) {
    val contentAlpha get() = when {
        !enabled -> .38f
        needsModeSwitch -> .66f
        else -> 1f
    }
}

@Composable
internal fun modeAwareActions(
    actions: List<ReaderAction>,
    paged: Boolean,
    isTtsActive: Boolean,
    onChangeRenderMode: (RenderMode) -> Unit,
): Map<Control, ReaderAction> {
    var switchTarget by remember(paged, isTtsActive) { mutableStateOf<RenderMode?>(null) }
    switchTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { switchTarget = null },
            title = { Text(stringResource(R.string.reader_switch_mode_title)) },
            text = {
                Text(stringResource(if (target == RenderMode.VERTICAL_SCROLL)
                    R.string.reader_switch_mode_for_auto_scroll else R.string.reader_switch_mode_for_page_spread))
            },
            confirmButton = {
                TextButton(onClick = {
                    switchTarget = null
                    // Restore the reading position before allowing a new tool to move it.
                    onChangeRenderMode(target)
                }) { Text(stringResource(R.string.reader_switch_mode_action)) }
            },
            dismissButton = {
                TextButton(onClick = { switchTarget = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    return actions.associateBy({ it.key }) { action ->
        val target = action.key.switchTarget(paged)
        if (target == null) action else action.copy(
            enabled = action.enabled && !isTtsActive,
            needsModeSwitch = true,
            hold = null,
            click = { switchTarget = target },
        )
    }
}

internal data class ControlPanel(
    val layout: ControlLayout,
    val entries: Map<Control, ReaderAction>,
) {
    fun at(place: Place) = layout[place].mapNotNull(entries::get)
}

@Composable
internal fun ControlPicker(title: Int, selected: Int, options: List<Int>, close: () -> Unit, pick: (Int) -> Unit) {
    val inline = io.github.fpqc.doxa.shared.ui.LocalSettingsPage.current
    val choices: @Composable () -> Unit = {
        options.forEach { id ->
            Row(Modifier.fillMaxWidth().clickable { if (!inline) close(); pick(id) }.heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(id == selected, onClick = null)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(id))
            }
        }
    }
    if (inline) {
        Column { choices() }
        return
    }
    AlertDialog(
        onDismissRequest = close, title = { Text(stringResource(title)) },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                choices()
            }
        }
    )
}

@Composable
internal fun BarActions(actions: List<ReaderAction>) {
    actions.forEach { a ->
        key(a.key) {
            if (a.hold != null) {
                val colors = MaterialTheme.colorScheme
                Box(Modifier.size(48.dp).semantics {
                    a.value?.let { stateDescription = it }
                    a.checked?.let { toggleableState = androidx.compose.ui.state.ToggleableState(it) }
                }.clip(RoundedCornerShape(50))
                    .background(if (a.active) colors.secondaryContainer else Color.Transparent)
                    .combinedClickable(enabled = a.enabled, role = if (a.checked != null) Role.Switch else Role.Button,
                        onLongClickLabel = stringResource(a.holdLabel),
                        onLongClick = a.hold, onClick = a.click),
                    contentAlignment = Alignment.Center) {
                    ControlIcon(a, a.label, tint = when {
                        !a.enabled || a.needsModeSwitch -> colors.onSurface.copy(alpha = a.contentAlpha)
                        a.active -> colors.primary
                        else -> colors.onSurface
                    })
                }
            } else SharedTooltipIconButton(
                text = a.label,
                description = a.value,
                onClick = a.click, enabled = a.enabled, active = a.active,
                modifier = Modifier.semantics {
                    contentDescription = a.label
                    a.value?.let { stateDescription = it }
                    if (!a.enabled) disabled()
                    a.checked?.let {
                        role = Role.Switch
                        toggleableState = androidx.compose.ui.state.ToggleableState(it)
                    }
                }
            ) {
                ControlIcon(a, tint = when {
                    !a.enabled || a.needsModeSwitch -> MaterialTheme.colorScheme.onSurface.copy(alpha = a.contentAlpha)
                    a.active -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurface
                })
            }
        }
    }
}

internal fun <T> packedRows(items: List<T>, single: Boolean, wide: (T) -> Boolean): List<List<T>> {
    val rows = mutableListOf<List<T>>()
    for (item in items) {
        val last = rows.lastOrNull()
        if (!single && !wide(item) && last?.size == 1 && !wide(last.first())) {
            rows[rows.lastIndex] = last + item
        } else rows.add(listOf(item))
    }
    return rows
}

@Composable
internal fun ControlGrid(
    items: List<ReaderAction>,
    wide: Set<Control>,
    tile: @Composable (ReaderAction, Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val single = maxWidth < 104.dp
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            packedRows(items, single) { it.key in wide }.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { a ->
                        Box(Modifier.weight(1f)) { tile(a, a.key in wide) }
                    }
                    if (row.size == 1 && !single && row.first().key !in wide) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun ControlIcon(a: ReaderAction, label: String? = null, tint: Color = LocalContentColor.current) {
    // Bookmark, rotation and speech already change glyphs. Other active tools need a visible cue too.
    Box(Modifier.size(24.dp)) {
        Icon(a.icon, label, Modifier.fillMaxSize(), tint = tint)
        if (a.active && (a.key == ReaderTool.KEEP_SCREEN_ON.control || a.key == ReaderTool.PERCEPTION_LINES.control)) {
            Icon(Icons.Default.Check, null, Modifier.align(Alignment.BottomEnd).offset(6.dp, 6.dp).size(14.dp)
                .background(tint, androidx.compose.foundation.shape.CircleShape).padding(1.dp),
                tint = if (tint.luminance() > .18f) Color.Black else Color.White)
        }
    }
}

@Composable
internal fun WideTileContent(a: ReaderAction) {
    val subtitle = a.value ?: a.checked?.let { stringResource(if (it) R.string.qs_on else R.string.qs_off) }
    Box(Modifier.size(44.dp).background(LocalContentColor.current.copy(alpha = .12f),
        androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
        ControlIcon(a)
    }
    Column(Modifier.padding(start = 8.dp)) {
        Text(a.label, style = MaterialTheme.typography.labelLarge)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
            modifier = if (a.value == null) Modifier.clearAndSetSemantics {} else Modifier)
    }
}

@Composable
internal fun CompactLabel(label: String) {
    Text(label, Modifier.fillMaxWidth().padding(top = 4.dp).clearAndSetSemantics {},
        textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelSmall,
        maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickTile(a: ReaderAction, wide: Boolean, labels: Boolean, duration: Int, close: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val on = a.active && a.enabled
    val radius by animateDpAsState(if (on || !wide) 24.dp else 36.dp, tween(duration), label = "Tile radius")
    val fill by animateColorAsState(if (on) colors.primary else colors.surfaceContainerHighest,
        tween(duration), label = "Tile background")
    val ink by animateColorAsState(if (on) colors.onPrimary else colors.onSurface,
        tween(duration), label = "Tile foreground")
    val interaction = if (a.checked != null && a.hold == null) {
        Modifier.toggleable(a.checked, enabled = a.enabled, role = Role.Switch) { a.click() }
    } else if (a.hold != null) {
        Modifier.semantics {
            a.checked?.let { toggleableState = androidx.compose.ui.state.ToggleableState(it) }
        }.combinedClickable(enabled = a.enabled, role = if (a.checked != null) Role.Switch else Role.Button,
            onLongClickLabel = stringResource(a.holdLabel),
            onLongClick = { close(); a.hold() }, onClick = { if (a.checked == null) close(); a.click() })
    } else {
        Modifier.clickable(enabled = a.enabled, role = Role.Button) { close(); a.click() }
    }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(a.label) } },
        enableUserInput = a.hold == null,
        state = rememberTooltipState()
    ) {
        Column(interaction.semantics { if (!wide) a.value?.let { stateDescription = it } }) {
            Surface(shape = RoundedCornerShape(radius), color = fill, contentColor = ink.copy(alpha = a.contentAlpha)) {
                if (wide) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) { WideTileContent(a) }
                } else {
                    CompactShadeContent(a, labels)
                }
            }
        }
    }
}

@Composable
private fun CompactShadeContent(action: ReaderAction, labels: Boolean) {
    val label = when (action.key) {
        ReaderTool.SCREEN_ORIENTATION.control -> stringResource(R.string.qs_rotation)
        ReaderTool.KEEP_SCREEN_ON.control -> stringResource(R.string.qs_awake)
        spreadControl -> stringResource(R.string.qs_spread)
        else -> action.label
    }
    val value = action.value ?: if (action.key == ReaderTool.KEEP_SCREEN_ON.control && action.checked != null) {
        stringResource(if (action.checked) R.string.qs_on else R.string.qs_off)
    } else null
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (labels && maxWidth >= 160.dp) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ControlIcon(action, action.label)
                Column(Modifier.weight(1f).clearAndSetSemantics {}) {
                    Text(label, style = MaterialTheme.typography.labelLarge)
                    if (value != null) Text(value, style = MaterialTheme.typography.bodySmall)
                }
            }
        } else {
            StackedShadeIcon(action, labels, label, value)
        }
    }
}

@Composable
private fun StackedShadeIcon(action: ReaderAction, labels: Boolean, label: String, value: String?) {
    Column(Modifier.fillMaxWidth().heightIn(min = if (labels) 88.dp else 52.dp)
        .padding(horizontal = 3.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        ControlIcon(action, action.label)
        if (labels) {
            CompactLabel(label)
            if (value != null) {
                Text(value, Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.bodySmall,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun ReaderWindow(close: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f) }
        content()
    }
}

@Composable
internal fun QuickShade(
    panel: ControlPanel,
    extras: List<ReaderAction>,
    top: Dp,
    duration: Int,
    close: () -> Unit,
    edit: () -> Unit,
    settings: () -> Unit,
    brightnessTile: (@Composable () -> Unit)? = null,
) {
    ReaderWindow(close) { ShadeContent(panel, extras, top, duration, close, edit, settings, brightnessTile) }
}

@Composable
internal fun ShadeContent(
    panel: ControlPanel, extras: List<ReaderAction>, top: Dp, duration: Int,
    close: () -> Unit, edit: () -> Unit, settings: () -> Unit,
    brightnessTile: (@Composable () -> Unit)? = null,
) {
    val slide = remember { Animatable(1f) }
    LaunchedEffect(Unit) { slide.animateTo(0f, tween(duration)) }
    val title = stringResource(R.string.qs_shade)
    Box(Modifier.fillMaxSize().semantics { paneTitle = title }) {
        Box(Modifier.matchParentSize().clickable(
            interactionSource = null, indication = null, onClick = close
        ).clearAndSetSemantics {})
        Surface(
            modifier = Modifier.align(AbsoluteAlignment.TopRight).fillMaxWidth(.5f).fillMaxHeight()
                .padding(top = top).graphicsLayer { translationX = size.width * slide.value }
                .testTag("ReaderQuickShade"),
            shadowElevation = 12.dp,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(
                WindowInsetsSides.Bottom + WindowInsetsSides.Right)).padding(horizontal = 8.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                    ControlGrid(panel.at(Place.SHADE) + extras, panel.layout.wide + extras.map { it.key }) { a, wide ->
                        if (wide && a.key == ReaderTool.BRIGHTNESS.control && brightnessTile != null) {
                            brightnessTile()
                        } else {
                            QuickTile(a, wide, panel.layout.compactLabels, duration, close)
                        }
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton(onClick = { close(); edit() }) {
                        Icon(Icons.Default.Dashboard2Edit, stringResource(R.string.qs_edit))
                    }
                    IconButton(onClick = { close(); settings() }) {
                        Icon(Icons.Default.Settings, stringResource(R.string.qs_settings))
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberBarSpace(narration: Boolean = false): BarSpace {
    val density = LocalDensity.current
    val safe = WindowInsets.safeDrawing
    val dir = LocalLayoutDirection.current
    val width = LocalWindowInfo.current.containerSize.width - safe.getLeft(density, dir) - safe.getRight(density, dir)
    return BarSpace.measured((width / density.density).toInt(), narration)
}

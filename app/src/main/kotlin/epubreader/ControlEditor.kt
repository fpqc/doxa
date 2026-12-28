package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.fpqc.doxa.R
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.animateBounds
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.roundToInt

@Composable
private fun Place.title() = stringResource(when (this) {
    Place.TOP -> R.string.qs_top
    Place.BOTTOM -> R.string.qs_bottom
    Place.SHADE -> R.string.qs_shade
    Place.AVAILABLE -> R.string.qs_available
})

@Composable
private fun Modifier.destination(d: ControlDraft, p: Place, item: Control? = null): Modifier {
    val slot = ControlSlot(p, item)
    DisposableEffect(slot, d) { onDispose { d.bounds.remove(slot) } }
    return onGloballyPositioned {
        d.bounds[slot] = if (item == null || p == Place.TOP || p == Place.BOTTOM) it.boundsInRoot()
            else androidx.compose.ui.geometry.Rect(it.positionInRoot(), it.size.toSize())
    }
}

@Composable
private fun Item(
    a: ReaderAction,
    p: Place,
    d: ControlDraft,
    space: BarSpace,
    wide: Boolean = false,
    preview: Boolean = false,
    scroll: ScrollState? = null,
    second: Boolean = false,
) {
    val key = a.key
    val placed = p != Place.AVAILABLE
    val tile = p == Place.SHADE
    val colors = MaterialTheme.colorScheme
    val selected = d.selected == key && d.grabbed == null
    val highlight = preview && (key == d.grabbed || key == d.target?.swap)
    val active = tile && a.active && a.enabled
    val shape = RoundedCornerShape(if (active) 24.dp else 36.dp)
    val move = stringResource(R.string.qs_move)
    val resize = stringResource(if (wide) R.string.qs_shrink else R.string.qs_expand)
    val sizeLabel = if (wide) "1 × 2" else "1 × 1"
    val reveal = remember(key) { BringIntoViewRequester() }
    if (selected && !preview) LaunchedEffect(d.layout, p) {
        // Dropping or undoing can repack rows after the finger has left the viewport.
        withFrameNanos { }
        reveal.bringIntoView()
    }
    val body = if (preview) Modifier.clearAndSetSemantics { testTag = "Preview-" + a.key.id } else Modifier.destination(d, p, key)
        .bringIntoViewRequester(reveal)
        .semantics(mergeDescendants = true) {
            contentDescription = a.label
            this.selected = selected
            if (tile) {
                stateDescription = sizeLabel
                liveRegion = LiveRegionMode.Polite
            }
            customActions = buildList {
                add(CustomAccessibilityAction(move) { d.chooser = key; true })
                if (tile) add(CustomAccessibilityAction(resize) { d.resize(key); true })
            }
        }
        .pointerInput(key, d, space, p, scroll) {
            val start: (Offset) -> Unit = { local ->
                d.bounds[ControlSlot(p, key)]?.let { rect ->
                    d.selected = key
                    d.point = rect.topLeft + local
                    d.grabbed = key
                }
            }
            val drag: (androidx.compose.ui.input.pointer.PointerInputChange, Offset) -> Unit = { change, delta ->
                change.consume()
                d.point += delta
                d.target = d.locate(key, d.point, space)
            }
            val bar = p == Place.TOP || p == Place.BOTTOM
            if ((bar && d.layout[p].size <= space.capacity(p)) ||
                (!bar && scroll?.maxValue == 0)) {
                detectDragGestures(start, { d.release(space) }, d::cancel, drag)
            } else {
                detectDragGesturesAfterLongPress(start, { d.release(space) }, d::cancel, drag)
            }
        }
        .clickable { d.selected = key; if (!placed) d.chooser = key }
    Box(body, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                Row(
                    Modifier.then(if (tile || !placed) Modifier.fillMaxWidth() else Modifier.width(48.dp))
                        .heightIn(min = if (tile) 72.dp else 48.dp)
                        .background(when {
                            highlight -> colors.primaryContainer
                            active -> colors.primary
                            tile || !placed || d.grabbed == key -> colors.surfaceContainerHighest
                            else -> Color.Transparent
                        }, shape)
                        .border(if (selected || highlight) 2.dp else 0.dp,
                            if (selected || highlight) colors.primary else Color.Transparent, shape)
                        .padding(start = if (wide) 10.dp else 0.dp,
                            end = if (wide && selected) 28.dp else if (wide) 10.dp else 0.dp, top = 6.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (preview || d.grabbed != key) {
                        val ink = when {
                            highlight -> colors.onPrimaryContainer
                            active -> colors.onPrimary
                            else -> colors.onSurface
                        }
                        CompositionLocalProvider(LocalContentColor provides ink) {
                            if (wide) Row(Modifier.fillMaxWidth().clearAndSetSemantics {},
                                verticalAlignment = Alignment.CenterVertically) {
                                WideTileContent(a)
                            } else ControlIcon(a)
                        }
                    }
                }
                if (tile && selected && !preview) {
                    val atStart = !wide && second
                    // Align a 34 dp circle in its 48 dp target with 4 dp outside the tile.
                    val offset = (48.dp - 34.dp) / 2 + 4.dp
                    ResizeHandle(
                        Modifier.align(if (atStart) Alignment.CenterStart else Alignment.CenterEnd)
                            .offset(x = if (atStart) -offset else offset),
                        resize, towardStart = wide || second
                    ) { d.resize(key) }
                }
            }
            // Keep labels and drop targets stable while the shade preference is a draft.
            if (tile && !wide) CompactLabel(a.label)
            if (!placed) Text(a.label, Modifier.padding(top = 4.dp), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall)
        }
        if (!placed) Icon(Icons.Default.Add, null, Modifier.align(Alignment.TopEnd).size(20.dp)
            .background(colors.primary, RoundedCornerShape(10.dp)), tint = colors.onPrimary)

    }
}

@Composable
private fun ResizeHandle(modifier: Modifier, label: String, towardStart: Boolean, resize: () -> Unit) {
    val left = towardStart != (LocalLayoutDirection.current == LayoutDirection.Rtl)
    val currentResize by rememberUpdatedState(resize)
    val colors = MaterialTheme.colorScheme
    IconButton(onClick = resize, modifier = modifier.size(48.dp).testTag("TileResize")
        .pointerInput(left) {
            var distance = 0f
            detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
                if ((if (left) -distance else distance) > 14.dp.toPx()) currentResize()
            }) { change, delta ->
                change.consume()
                distance += delta
            }
        }) {
        Box(Modifier.size(34.dp).testTag("ResizeCircle").background(colors.primary, RoundedCornerShape(50))
            .border(2.dp, colors.surfaceContainer, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
            Icon(if (left) Icons.Default.KeyboardArrowLeft else Icons.Default.KeyboardArrowRight,
                label, Modifier.size(24.dp), tint = colors.onPrimary)
        }
    }
}

@Composable
private fun ControlBar(
    p: Place, panel: ControlPanel, d: ControlDraft, space: BarSpace, title: String, compact: Boolean,
) {
    val barName = p.title()
    if (!compact && p == Place.TOP) Text(barName, Modifier.padding(start = 6.dp, top = 6.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val dragging = d.grabbed != null
    Box(if (p == Place.BOTTOM) Modifier.semantics {
        isTraversalGroup = true
        contentDescription = barName
    } else Modifier) {
        BarRow(p, panel, d, space, title, compact, preview = false, hidden = dragging)
        if (dragging) {
            val view = d.preview(p, space) ?: panel.layout
            BarRow(p, panel.copy(layout = view), d, space, title, compact, preview = true)
        }
    }
}

@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@Composable
private fun BarRow(
    p: Place, panel: ControlPanel, d: ControlDraft, space: BarSpace, title: String,
    compact: Boolean, preview: Boolean, hidden: Boolean = false,
) {
    val top = p == Place.TOP
    val colors = MaterialTheme.colorScheme
    val overflow = panel.layout[p].size > space.capacity(p)
    LookaheadScope {
        Row(Modifier.fillMaxWidth().alpha(if (hidden) 0f else 1f)
            .then(if (preview) Modifier.clearAndSetSemantics {} else Modifier.destination(d, p))
            .then(if (overflow && !preview) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
            .background(if (d.target?.place == p) colors.secondaryContainer else colors.surfaceContainer,
                RoundedCornerShape(24.dp)).padding(horizontal = 4.dp, vertical = if (compact) 0.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (top) Arrangement.Start else Arrangement.SpaceAround) {
            if (top) {
                Icon(Icons.Default.KeyboardArrowLeft, null)
                Text(title, Modifier.weight(1f).padding(horizontal = 6.dp), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            }
            panel.at(p).forEach { a ->
                key(a.key) {
                    if (preview) Box(Modifier.animateBounds(this@LookaheadScope, boundsTransform = { _, _ ->
                        androidx.compose.animation.core.spring(dampingRatio = .8f, stiffness = 700f)
                    })) {
                        Item(a, p, d, space, preview = true)
                    } else Item(a, p, d, space)
                }
            }
            repeat((space.capacity(p) - panel.layout[p].size).coerceAtLeast(0)) {
                IconButton(enabled = !preview, onClick = { d.addTo = p }) {
                    Box(Modifier.size(36.dp).background(
                        Color.Transparent, RoundedCornerShape(18.dp))
                        .border(1.dp, colors.outline, RoundedCornerShape(18.dp)),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Add, stringResource(R.string.qs_add), tint = colors.primary)
                    }
                }
            }
            if (top) Icon(Icons.Default.MoreVert, null)
        }
    }
}

@Composable
private fun MoveDialog(d: ControlDraft, panel: ControlPanel, space: BarSpace) {
    val chosen = d.chooser
    val placing = d.addTo
    if (chosen == null && placing == null) return
    val close = { d.chooser = null; d.addTo = null }
    AlertDialog(onDismissRequest = close, confirmButton = {
        TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) }
    }, title = { Text(chosen?.let { panel.entries[it]?.label } ?: stringResource(R.string.qs_add)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (placing != null) {
                    panel.entries.values.filter { d.layout.home(it.key) != placing }.forEach { a ->
                        TextButton(onClick = {
                            d.move(a.key, Placement(placing, d.layout[placing].size), space)
                        }) { Text(a.label) }
                    }
                } else if (chosen != null) {
                    Place.entries.forEach { p ->
                        val row = d.layout[p]
                        if (space.capacity(p) > 0) {
                            val full = row.size >= space.capacity(p) && d.layout.home(chosen) != p
                            Text(p.title(), Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.primary)
                            if (p != Place.AVAILABLE) {
                                row.take(space.capacity(p)).forEachIndexed { index, other ->
                                    if (other != chosen) panel.entries[other]?.let { action ->
                                        val pos = if (full) index else (row - chosen).indexOf(other)
                                        TextButton(onClick = { d.move(chosen, Placement(p, pos), space) }) {
                                            Text(stringResource(if (full) R.string.qs_swap else R.string.qs_before, action.label))
                                        }
                                    }
                                }
                            }
                            if (!full) TextButton(onClick = {
                                d.move(chosen, Placement(p, row.size), space)
                            }) {
                                val last = (row - chosen).lastOrNull()?.let { panel.entries[it]?.label }
                                Text(when {
                                    p == Place.AVAILABLE -> stringResource(R.string.action_remove)
                                    last == null -> stringResource(R.string.qs_add)
                                    else -> stringResource(R.string.qs_after, last)
                                })
                            }
                        }
                    }
                }
            }
        })
}

@Composable
private fun ControlList(
    modifier: Modifier, p: Place, panel: ControlPanel, d: ControlDraft, space: BarSpace,
) {
    val colors = MaterialTheme.colorScheme
    val border = if (d.target?.place == p || (d.grabbed == null && d.selected?.let { d.layout.home(it) } == p))
        colors.primary else Color.Transparent
    val shape = RoundedCornerShape(22.dp)
    val scroll = rememberScrollState()
    val edge = with(LocalDensity.current) { 40.dp.toPx() }
    val grabbed = d.grabbed
    // A held drag away from an edge should settle just like any other animation.
    fun speed() = d.bounds[ControlSlot(p)]?.let { dragScrollSpeed(it, d.point, edge) } ?: 0f
    val autoScroll = when {
        speed() < 0f -> scroll.canScrollBackward
        speed() > 0f -> scroll.canScrollForward
        else -> false
    }
    if (grabbed != null && autoScroll) LaunchedEffect(d, grabbed, p, edge, space) {
        var last = withFrameNanos { it }
        while (d.grabbed == grabbed) {
            val now = withFrameNanos { it }
            val seconds = ((now - last) / 1e9f).coerceAtMost(.05f)
            last = now
            if (scroll.scrollBy(speed() * seconds) != 0f) {
                // Wait for the item bounds resulting from this scroll.
                withFrameNanos { }
                if (d.grabbed == grabbed) d.target = d.locate(grabbed, d.point, space)
            }
        }
    }
    Column(modifier) {
        Text(p.title(), Modifier.padding(horizontal = 6.dp, vertical = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        Box(Modifier.fillMaxSize().destination(d, p).clip(shape)
            .background(colors.surfaceContainer).border(1.5.dp, border, shape)
            .verticalScroll(scroll).padding(8.dp)) {
            val dragging = grabbed != null
            val wideKeys = if (p == Place.SHADE) panel.layout.wide else emptySet()
            Box(Modifier.alpha(if (dragging) 0f else 1f)) {
                val items = panel.at(p)
                if (items.isEmpty()) Text(stringResource(R.string.qs_empty), Modifier.padding(8.dp))
                // Animate width edits only. After a move or Undo, reveal the
                // final slot immediately, even when it is many screens away.
                if (p == Place.SHADE) key(panel.layout[p]) {
                    EditableTiles(items, wideKeys, d, space, p, scroll)
                } else ControlGrid(items, wideKeys) { a, wide -> Item(a, p, d, space, wide, scroll = scroll) }
            }
            // Keep the gesture receiver and measured slots stationary. Only the
            // visual layer follows insertion candidates, including the source gap.
            if (dragging) {
                val view = d.preview(p, space) ?: panel.layout
                EditableTiles(panel.copy(layout = view).at(p), wideKeys, d, space, p, scroll, preview = true)
            }
        }
    }
}

@Composable
private fun EditAction(icons: Boolean, icon: ImageVector, label: String, click: () -> Unit) {
    if (icons) {
        IconButton(onClick = click) { Icon(icon, label) }
        return
    }
    Column(Modifier.clickable(onClick = click).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest,
            RoundedCornerShape(22.dp)).padding(horizontal = 12.dp, vertical = 4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun ControlEditor(
    title: String,
    panel: ControlPanel,
    space: BarSpace,
    close: () -> Unit,
    save: (ControlLayout) -> Unit,
) {
    val d = remember(panel.layout, panel.entries.keys) { ControlDraft(panel.layout.available(panel.entries.keys)) }
    var discard by remember { mutableStateOf(false) }
    val cancel = {
        when {
            d.grabbed != null -> d.cancel()
            d.changed -> discard = true
            else -> close()
        }
    }
    val current = ControlPanel(d.layout, panel.entries)
    val editor: @Composable () -> Unit = {
        EditorContent(title, current, space, d, cancel) { save(panel.layout.withEdits(d.layout)); close() }
        MoveDialog(d, current, space)
        if (discard) AlertDialog(onDismissRequest = { discard = false },
            title = { Text(stringResource(R.string.qs_discard)) },
            confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.qs_discard_action)) } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text(stringResource(R.string.action_cancel)) } })
    }
    if (io.github.fpqc.doxa.shared.ui.LocalSettingsPage.current) {
        androidx.activity.compose.BackHandler(onBack = cancel)
        Box(Modifier.fillMaxWidth().height(580.dp)) { editor() }
    } else ReaderWindow(cancel, editor)
}

@Composable
internal fun EditorContent(
    title: String, current: ControlPanel, space: BarSpace, d: ControlDraft, cancel: () -> Unit, commit: () -> Unit,
) {
    val density = LocalDensity.current.density
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    SideEffect { d.density = density; d.rtl = rtl }
    val editorName = stringResource(R.string.qs_edit)
    Surface(Modifier.fillMaxSize().semantics { paneTitle = editorName }) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxHeight < 540.dp
            val icons = compact || maxWidth < 360.dp || LocalDensity.current.fontScale > 1.25f
            val colors = MaterialTheme.colorScheme
            val selected = d.selected?.let { current.entries[it] }
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (icons) IconButton(onClick = cancel) {
                        Icon(Icons.Default.Close, stringResource(R.string.action_cancel))
                    } else TextButton(onClick = cancel) { Text(stringResource(R.string.action_cancel)) }
                    Text(stringResource(R.string.qs_edit), Modifier.weight(1f), textAlign = TextAlign.Center,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    if (compact) IconToggleButton(d.layout.compactLabels, d::showCompactLabels) {
                        Icon(Icons.Default.TextFields,
                            stringResource(R.string.qs_compact_labels))
                    }
                    IconButton(onClick = d::restoreLayout, enabled = d.grabbed == null) {
                        Icon(Icons.Default.Refresh, stringResource(R.string.qs_restore_layout))
                    }
                    IconButton(onClick = d::undo, enabled = d.canUndo) {
                        Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.qs_undo))
                    }
                    if (icons) IconButton(onClick = commit) {
                        Icon(Icons.Default.Check, stringResource(R.string.action_done))
                    } else Button(onClick = commit) { Text(stringResource(R.string.action_done)) }
                }
                ControlBar(Place.TOP, current, d, space, title, compact)
                Row(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ControlList(Modifier.weight(1f), Place.AVAILABLE, current, d, space)
                    ControlList(Modifier.weight(1f), Place.SHADE, current, d, space)
                }
                if (!compact) Row(Modifier.fillMaxWidth()
                    .toggleable(d.layout.compactLabels, role = Role.Switch, onValueChange = d::showCompactLabels)
                    .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.qs_compact_labels), Modifier.weight(1f).padding(end = 12.dp),
                        style = MaterialTheme.typography.bodyMedium)
                    Switch(d.layout.compactLabels, onCheckedChange = null, modifier = Modifier.testTag("ShadeLabelsSwitch"))
                }
                ControlBar(Place.BOTTOM, current, d, space, title, compact)
                Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 64.dp).background(colors.surfaceContainer)
                    .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (selected != null) {
                        val p = d.layout.home(selected.key)
                        Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                            Text(selected.label, maxLines = if (icons) 1 else 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelLarge)
                            val dest = d.target
                            val swap = dest?.swap?.let { current.entries[it] }
                            Text(when {
                                swap != null -> stringResource(R.string.qs_swap, swap.label)
                                dest != null -> stringResource(R.string.qs_drop, dest.place.title())
                                else -> p.title()
                            }, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.primary, style = MaterialTheme.typography.labelSmall)
                        }
                        if (d.grabbed == null) {
                            if (p == Place.SHADE) EditAction(icons, Icons.Default.SwapHoriz,
                                stringResource(if (selected.key in d.layout.wide) R.string.qs_shrink else R.string.qs_expand)
                            ) { d.resize(selected.key) }
                            EditAction(icons, Icons.Default.ImportExport, stringResource(R.string.qs_move)) {
                                d.chooser = selected.key
                            }
                            if (p != Place.AVAILABLE) EditAction(icons, Icons.Default.Remove,
                                stringResource(R.string.action_remove)) {
                                d.move(selected.key, Placement(Place.AVAILABLE, 0), space)
                            }
                        }
                    } else Text(stringResource(R.string.qs_hint), maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
            }
            d.grabbed?.let { key ->
                current.entries[key]?.let { DraggedControl(it, d) }
            }
        }
    }
}

@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class, ExperimentalLayoutApi::class)
@Composable
private fun EditableTiles(
    items: List<ReaderAction>, wideKeys: Set<Control>, draft: ControlDraft, space: BarSpace,
    place: Place, scroll: ScrollState, preview: Boolean = false,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val full = maxWidth
        val half = with(LocalDensity.current) { ((full.roundToPx() - 8.dp.roundToPx()) / 2).toDp() }
        val secondKeys = packedRows(items, full < 104.dp) { it.key in wideKeys }
            .mapNotNull { it.getOrNull(1)?.key }.toSet()
        LookaheadScope {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                maxItemsInEachRow = 2
            ) {
                items.forEach { action ->
                    key(action.key) {
                        val wide = action.key in wideKeys
                        Box(Modifier.animateBounds(this@LookaheadScope, boundsTransform = { _, _ ->
                            androidx.compose.animation.core.spring(dampingRatio = .8f, stiffness = 700f)
                        }).width(if (wide || full < 104.dp) full else half)) {
                            Item(action, place, draft, space, wide, preview, scroll, action.key in secondKeys)
                        }
                    }
                }
            }
        }
    }
}

// Follow the finger without animating its coordinates. Only the shape follows
// the candidate destination, so an interrupted move can reverse immediately.
@Composable
private fun DraggedControl(action: ReaderAction, draft: ControlDraft) {
    val place = draft.target?.place ?: Place.entries.firstOrNull { action.key in draft.layout[it] } ?: return
    val bar = place == Place.TOP || place == Place.BOTTOM
    val wide = place == Place.SHADE && action.key in draft.layout.wide
    val area = draft.bounds[ControlSlot(place)]
    val full = with(LocalDensity.current) { ((area?.width ?: 0f).toDp() - 16.dp).coerceAtLeast(0.dp) }
    val targetWidth = when {
        bar -> 48.dp
        full <= 0.dp -> 72.dp
        wide || full < 104.dp -> full
        else -> (full - 8.dp) / 2
    }
    val motion = spring<Dp>(dampingRatio = .8f, stiffness = 700f)
    val width by animateDpAsState(targetWidth, motion, label = "Drag width")
    val height by animateDpAsState(if (place == Place.SHADE) 72.dp else 48.dp, motion, label = "Drag height")
    val colors = MaterialTheme.colorScheme
    Box(Modifier.absoluteOffset {
        IntOffset(draft.point.x.roundToInt() - width.roundToPx() / 2,
            draft.point.y.roundToInt() - height.roundToPx() / 2 - 40.dp.roundToPx())
    }.size(width, height).clearAndSetSemantics { testTag = "DraggedControl" }
        .clip(RoundedCornerShape(50)).background(colors.primary), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides colors.onPrimary) {
            if (wide && width >= 104.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    WideTileContent(action)
                }
            } else ControlIcon(action)
        }
    }
}

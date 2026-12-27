package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy
import kotlinx.coroutines.launch

internal enum class FormatTab(val label: Int) {
    Character(R.string.format_character), Paragraph(R.string.format_paragraph), Themes(R.string.reading_themes);

    val globalLabel get() = if (this == Themes) R.string.style_global_defaults else R.string.style_global_overrides
}

@Composable
internal fun FormatDrawer(
    place: Place,
    local: (FormatTab) -> Boolean,
    changeLocal: (FormatTab, Boolean) -> Unit,
    reset: (FormatTab) -> Unit,
    dismiss: () -> Unit,
    styleEditor: StyleEditor? = null,
    actions: (@Composable () -> Unit)? = null,
    content: @Composable (FormatTab) -> Unit
) {
    ReaderToolDrawer(
        place, R.string.content_desc_text_formatting, "Format", "epub_format_tab",
        FormatTab.entries, { it.label }, R.string.style_this_book, { it.globalLabel },
        local, changeLocal, dismiss, actions = actions, reset = { if (it == FormatTab.Themes || styleEditor?.global == true) null else reset }
    ) { tab ->
        if (tab == FormatTab.Themes) content(tab)
        else Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (styleEditor?.global == true) OverrideOptions(styleEditor, tab)
            content(tab)
        }
    }
}

@Composable
internal fun <T : Enum<T>> ReaderToolDrawer(
    place: Place,
    titleId: Int,
    tag: String,
    preference: String,
    tabs: List<T>,
    label: (T) -> Int,
    localLabel: Int,
    globalLabel: (T) -> Int,
    local: (T) -> Boolean,
    changeLocal: (T, Boolean) -> Unit,
    dismiss: () -> Unit,
    reset: (T) -> ((T) -> Unit)? = { null },
    initialTab: T? = null,
    globalOnly: Boolean = false,
    actions: (@Composable () -> Unit)? = null,
    content: @Composable (T) -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("reader_prefs", Context.MODE_PRIVATE) }
    var tab by remember { mutableStateOf(initialTab ?: tabs.find {
        it.name == prefs.getString(preference, null)
    } ?: tabs.first()) }
    if (initialTab != null) {
        Column(Modifier.fillMaxWidth()) {
            if (globalOnly) Text(stringResource(globalLabel(tab)))
            else ScopePicker(local(tab), localLabel, globalLabel(tab)) { changeLocal(tab, it) }
            PrimaryTabRow(selectedTabIndex = tabs.indexOf(tab)) {
                for (item in tabs) Tab(selected = tab == item, onClick = { tab = item },
                    text = { Text(stringResource(label(item))) })
            }
            key(tab) { content(tab) }
        }
        return
    }
    val edge = remember { place }
    val side = edge == Place.SHADE
    val top = edge == Place.TOP
    val direction = if (top) -1f else 1f
    val motion = rememberReaderMotionPolicy().durationMillis(260)
    val offset = remember { Animatable(1f) }
    var drag by remember { mutableFloatStateOf(0f) }
    var closing by remember { mutableStateOf(false) }
    var extent by remember { mutableFloatStateOf(1f) }
    val scope = rememberCoroutineScope()
    val onDismiss by rememberUpdatedState(dismiss)
    fun settle(close: Boolean) {
        if (closing) return
        closing = close
        scope.launch {
            offset.snapTo((offset.value + drag).coerceIn(0f, 1f))
            drag = 0f
            offset.animateTo(if (close) 1f else 0f, tween(motion))
            if (close) onDismiss()
        }
    }
    val threshold = with(LocalDensity.current) { 600.dp.toPx() }
    val title = stringResource(titleId)
    val close = stringResource(R.string.action_close)
    ReaderWindow({ settle(true) }) {
        LaunchedEffect(Unit) { offset.animateTo(0f, tween(motion)) }
        Box(Modifier.fillMaxSize(), contentAlignment = when {
            side -> AbsoluteAlignment.CenterRight
            top -> Alignment.TopCenter
            else -> Alignment.BottomCenter
        }) {
            Box(Modifier.matchParentSize().clickable(interactionSource = null, indication = null) { settle(true) })
            val shape = when {
                side -> androidx.compose.foundation.shape.AbsoluteRoundedCornerShape(topLeft = 26.dp, bottomLeft = 26.dp)
                top -> RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp)
                else -> RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
            }
            val dimensions = if (side) Modifier.widthIn(max = 430.dp).fillMaxWidth(.92f).fillMaxHeight()
                else Modifier.fillMaxWidth().fillMaxHeight(.76f)
            Surface(
                modifier = dimensions.onSizeChanged { extent = (if (side) it.width else it.height).coerceAtLeast(1).toFloat() }.testTag("${tag}Drawer").semantics { paneTitle = title }
                    .graphicsLayer {
                        val delta = direction * (offset.value + drag).coerceIn(0f, 1f)
                        if (side) translationX = size.width * delta else translationY = size.height * delta
                    },
                shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .96f)
            ) {
                val grip = if (side) Modifier.width(36.dp).fillMaxHeight() else Modifier.fillMaxWidth().height(40.dp)
                Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Horizontal + when {
                        side -> WindowInsetsSides.Vertical
                        top -> WindowInsetsSides.Top
                        else -> WindowInsetsSides.Bottom
                    }
                ))) {
                    Column(if (side) Modifier.absolutePadding(left = 36.dp)
                        else if (top) Modifier.padding(bottom = 40.dp) else Modifier.padding(top = 40.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (globalOnly) Text(stringResource(globalLabel(tab)), Modifier.weight(1f))
                            else ScopePicker(local(tab), localLabel, globalLabel(tab), Modifier.weight(1f)) {
                                changeLocal(tab, it)
                            }
                            reset(tab)?.let { action ->
                                TextButton({ action(tab) }) { Text(stringResource(R.string.action_reset)) }
                            }
                            actions?.invoke()
                            IconButton({ settle(true) }) { Icon(Icons.Default.Close, close) }
                        }
                        PrimaryTabRow(selectedTabIndex = tab.ordinal, containerColor = Color.Transparent) {
                            for (item in tabs) Tab(selected = tab == item, onClick = {
                                tab = item
                                if (initialTab == null) prefs.edit().putString(preference, item.name).apply()
                            }, text = { Text(stringResource(label(item)), style = MaterialTheme.typography.labelMedium) })
                        }
                        key(tab) { content(tab) }
                    }
                    Box(grip.align(when {
                        side -> AbsoluteAlignment.CenterLeft
                        top -> Alignment.BottomCenter
                        else -> Alignment.TopCenter
                    }).testTag("${tag}Handle").semantics { onClick(close) { settle(true); true } }
                        .draggable(rememberDraggableState { delta ->
                            drag = (drag + direction * delta / extent).coerceIn(0f, 1f)
                        }, if (side) Orientation.Horizontal else Orientation.Vertical,
                            enabled = !closing && !offset.isRunning,
                            onDragStopped = { velocity ->
                                settle(drag > .28f || (drag > .02f && direction * velocity > threshold))
                            }), contentAlignment = Alignment.Center) {
                        Box((if (side) Modifier.size(4.dp, 34.dp) else Modifier.size(34.dp, 4.dp))
                            .clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.onSurfaceVariant))
                    }
                }
            }
        }
    }
}

@Composable
internal fun ScopePicker(
    local: Boolean,
    localLabel: Int,
    globalLabel: Int,
    modifier: Modifier = Modifier,
    changeLocal: (Boolean) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton({ menu = true }) {
            Text(stringResource(if (local) localLabel else globalLabel) + " ▾")
        }
        DropdownMenu(menu, { menu = false }) {
            for (choice in listOf(true, false)) DropdownMenuItem(
                text = { Text(stringResource(if (choice) localLabel else globalLabel)) },
                onClick = { menu = false; changeLocal(choice) })
        }
    }
}

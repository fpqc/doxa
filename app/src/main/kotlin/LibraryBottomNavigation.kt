package io.github.fpqc.doxa

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerAppearance as Appearance
import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerCapabilities
import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerDestination as Destination
import io.github.fpqc.doxa.shared.ui.mobileUnifiedLibraryDrawerModel
import kotlin.math.roundToInt

private const val SHORTCUTS_KEY = "library_navigation_shortcuts"
internal val defaultShortcuts = listOf(
    Destination.HOME, Destination.LIBRARY, Destination.SHELVES, Destination.AUDIOBOOKS,
)

internal fun libraryShortcuts(saved: String?, available: List<Destination>): List<Destination> {
    val byId = available.associateBy { it.name }
    val requested = saved.orEmpty().split(',').mapNotNull(byId::get)
    return (requested + defaultShortcuts + available).filter { it in available }.distinct().take(4)
}

internal fun List<Destination>.chooseShortcut(slot: Int, choice: Destination) = toMutableList().apply {
    val occupied = indexOf(choice)
    if (occupied >= 0) this[occupied] = this[slot]
    this[slot] = choice
}

internal fun List<Destination>.moveShortcut(from: Int, to: Int) = toMutableList().apply {
    add(to, removeAt(from))
}

@Composable
internal fun LibraryBottomArea(miniPlayer: @Composable () -> Unit, actions: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // The controls below own the gesture inset. The standalone player normally adds it too.
        Box(Modifier.consumeWindowInsets(WindowInsets.navigationBars)) { miniPlayer() }
        actions()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CloudLibraryButton() {
    val service = LocalSftp.current
    val connected = service?.connected == true
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    var show by rememberSaveable { mutableStateOf(false) }
    val transfers = service?.transfers
    val demo = LocalCloudLibraryDemo.current?.enabled == true
    val pending = !demo && transfers != null && transfers.rows.isNotEmpty()
    fun dismiss() {
        transfers?.focus = null
        show = false
    }
    IconButton(onClick = {
        focus.clearFocus()
        if (service != null && !demo) service.openCloudLibrary() else show = true
    }) {
        if (pending && transfers?.active != null) {
            if (io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy().reduceMotion)
                CircularProgressIndicator(progress = { 1f }, modifier = Modifier.size(34.dp), strokeWidth = 2.dp)
            else CircularProgressIndicator(Modifier.size(34.dp), strokeWidth = 2.dp)
        } else if (pending) {
            Badge(Modifier.offset(x = 11.dp, y = (-10).dp), containerColor = MaterialTheme.colorScheme.primary)
        }
        if (connected) Icon(Icons.Default.Cloud, stringResource(R.string.cloud_library_connected),
            tint = MaterialTheme.colorScheme.primary)
        else Icon(painterResource(R.drawable.cloud_off), stringResource(R.string.cloud_library_disconnected),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .72f))
    }
    if (show) ModalBottomSheet(
        onDismissRequest = ::dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            val configured = service?.catalog?.collectAsState()?.value?.destination?.fingerprint != null
            Text(stringResource(if (configured) R.string.cloud_library_title else R.string.cloud_provider_connect),
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
            if (!configured && service == null) {
                val notice = rememberCloudLibraryNotice()
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CloudProviderOptions(notice)
                }
            } else CloudLibrarySettings()
        }
    }
}

private enum class Panel { MORE, SETTINGS, EDITOR, CLOUD_LIBRARY }

@Composable
internal fun LibraryBottomNavigation(
    section: UnifiedLibrarySection,
    onSelect: (UnifiedLibrarySection) -> Unit,
    onAppearance: (Appearance) -> Unit,
) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("reader_user_prefs", Context.MODE_PRIVATE)
    }
    var saved by remember(preferences) { mutableStateOf(preferences.getString(SHORTCUTS_KEY, null)) }
    LibraryNavigationContent(section, saved, onSelect, onAppearance) { shortcuts ->
        saved = shortcuts.joinToString(",") { it.name }
        preferences.edit().putString(SHORTCUTS_KEY, saved).apply()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryNavigationContent(
    section: UnifiedLibrarySection,
    saved: String?,
    onSelect: (UnifiedLibrarySection) -> Unit,
    onAppearance: (Appearance) -> Unit,
    onChange: (List<Destination>) -> Unit,
) {
    val model = remember {
        mobileUnifiedLibraryDrawerModel(
            MobileUnifiedLibraryDrawerCapabilities(
                catalogsAvailable = !BuildConfig.IS_OFFLINE,
                aiSettingsAvailable = !BuildConfig.IS_OFFLINE,
                separateLibrary = true,
            ),
        )
    }
    val shortcuts = remember(saved) { libraryShortcuts(saved, model.destinations) }
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        ShortcutBar(shortcuts, section, Modifier.navigationBarsPadding()) { destination ->
            if (destination == null) panel = Panel.MORE else onSelect(destination.section)
        }
    }
    val service = LocalSftp.current
    val demo = LocalCloudLibraryDemo.current?.enabled == true
    val current = panel ?: return
    ModalBottomSheet(
        onDismissRequest = { panel = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        key(current) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                if (current == Panel.MORE) {
                    for (item in model.destinations - shortcuts.toSet()) {
                        NavigationDrawerItem(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            label = { Text(stringResource(item.drawerLabelRes())) },
                            icon = { Icon(item.drawerIcon(), null) },
                            selected = section == item.section,
                            onClick = { panel = null; onSelect(item.section) },
                        )
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    MenuRow(R.string.library_nav_settings, { Icon(Icons.Default.Settings, null) }) {
                        panel = Panel.SETTINGS
                    }
                    for (item in model.appearance.sortedBy { it != Appearance.SETTINGS }) {
                        MenuRow(item.drawerLabelRes(), {
                            val resource = item.drawerIconRes()
                            if (resource == null) Icon(item.drawerVector(), null)
                            else Icon(painterResource(resource), null, Modifier.size(24.dp))
                        }) {
                            panel = null
                            onAppearance(item)
                        }
                    }
                } else {
                    val editing = current == Panel.EDITOR
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { panel = if (current == Panel.SETTINGS) Panel.MORE else Panel.SETTINGS }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                        }
                        Text(
                            stringResource(when (current) {
                                Panel.EDITOR -> R.string.library_nav_editor
                                Panel.CLOUD_LIBRARY -> R.string.cloud_library_title
                                else -> R.string.library_nav_settings
                            }),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                    if (current == Panel.CLOUD_LIBRARY) {
                        CloudLibrarySettings()
                    } else if (editing) {
                        ShortcutBar(shortcuts, section)
                        HorizontalDivider()
                        ShortcutEditor(shortcuts, model.destinations, onChange)
                    } else {
                        MenuRow(R.string.library_nav_editor, { Icon(Icons.Default.MoreVert, null) }) {
                            panel = Panel.EDITOR
                        }
                        MenuRow(R.string.cloud_library_title, { Icon(Icons.Default.Cloud, null) }) {
                            if (service == null || demo) panel = Panel.CLOUD_LIBRARY
                            else {
                                panel = null
                                service.openCloudLibrary()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuRow(label: Int, icon: @Composable () -> Unit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Spacer(Modifier.width(12.dp))
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ShortcutBar(
    shortcuts: List<Destination>,
    section: UnifiedLibrarySection,
    modifier: Modifier = Modifier,
    onClick: ((Destination?) -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().selectableGroup().height(IntrinsicSize.Min)) {
        // A null destination represents the fixed More slot, including in the read-only preview.
        for (item in shortcuts + listOf<Destination?>(null)) {
            val selected = item?.section == section || (item == null && shortcuts.none { it.section == section })
            val target = if (onClick == null) Modifier else Modifier.selectable(
                selected = selected, role = Role.Tab, onClick = { onClick(item) },
            )
            Column(
                Modifier.weight(1f).fillMaxHeight().heightIn(min = 64.dp).then(target).padding(vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier.size(56.dp, 32.dp)
                        .background(if (selected) colors.secondaryContainer else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        item?.drawerIcon() ?: Icons.Default.MoreVert, null,
                        tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    )
                }
                Text(
                    stringResource(item?.drawerLabelRes() ?: R.string.library_nav_more),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) colors.onSurface else colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun ShortcutEditor(
    shortcuts: List<Destination>,
    available: List<Destination>,
    onChange: (List<Destination>) -> Unit,
) {
    // Slot zero is on the right in RTL. Keep the physical direction in the spoken label too.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    shortcuts.forEachIndexed { index, item ->
        key(item) {
            var expanded by remember { mutableStateOf(false) }
            var height by remember { mutableIntStateOf(1) }
            var offset by remember { mutableFloatStateOf(0f) }
            Row(
                Modifier.fillMaxWidth().onSizeChanged { height = it.height }
                    .zIndex(if (offset == 0f) 0f else 1f)
                    .graphicsLayer { translationY = offset }
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Default.Menu, stringResource(R.string.content_desc_drag_to_reorder),
                    Modifier.size(48.dp).pointerInput(shortcuts) {
                        detectDragGestures(
                            onDragCancel = { offset = 0f },
                            onDragEnd = {
                                val to = (index + (offset / height).roundToInt()).coerceIn(shortcuts.indices)
                                offset = 0f
                                if (to != index) onChange(shortcuts.moveShortcut(index, to))
                            },
                        ) { change, delta ->
                            change.consume()
                            offset = (offset + delta.y).coerceIn(
                                -index * height.toFloat(), (shortcuts.lastIndex - index) * height.toFloat(),
                            )
                        }
                    }.padding(12.dp),
                )
                Box(Modifier.weight(1f)) {
                    Row(
                        Modifier.fillMaxWidth().clickable { expanded = true }.heightIn(min = 56.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(item.drawerLabelRes()), Modifier.weight(1f))
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded, { expanded = false }) {
                        for (option in available) {
                            DropdownMenuItem(
                                text = { Text(stringResource(option.drawerLabelRes())) },
                                leadingIcon = { Icon(option.drawerIcon(), null) },
                                onClick = {
                                    expanded = false
                                    onChange(shortcuts.chooseShortcut(index, option))
                                },
                            )
                        }
                    }
                }
                IconButton(enabled = index > 0, onClick = { onChange(shortcuts.moveShortcut(index, index - 1)) }) {
                    Icon(if (rtl) Icons.Default.KeyboardArrowRight else Icons.Default.KeyboardArrowLeft,
                        stringResource(if (rtl) R.string.library_nav_right else R.string.library_nav_left))
                }
                IconButton(
                    enabled = index < shortcuts.lastIndex,
                    onClick = { onChange(shortcuts.moveShortcut(index, index + 1)) },
                ) {
                    Icon(if (rtl) Icons.Default.KeyboardArrowLeft else Icons.Default.KeyboardArrowRight,
                        stringResource(if (rtl) R.string.library_nav_left else R.string.library_nav_right))
                }
            }
        }
    }
    TextButton(onClick = { onChange(defaultShortcuts) }, modifier = Modifier.padding(horizontal = 12.dp)) {
        Text(stringResource(R.string.library_nav_defaults))
    }
}

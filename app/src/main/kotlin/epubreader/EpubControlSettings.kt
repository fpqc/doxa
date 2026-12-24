package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.ReaderScreenOrientationMode
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.shared.ui.SharedReaderIcons

// Keep the lock upright inside the phone, even when landscape is selected.
private fun lockedScreen(name: String, frame: String) =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        val lock = "M8,11H9V9A3,3 0 0 1 15,9V11H16V17H8Z M10.5,11H13.5V9A1.5,1.5 0 0 0 10.5,9Z"
        addPath(PathParser().parsePathString(frame + lock).toNodes(), pathFillType = PathFillType.EvenOdd,
            fill = SolidColor(Color.Black))
    }.build()

private val portraitLock by lazy {
    lockedScreen("PortraitLock", "M6,1H18Q20,1 20,3V21Q20,23 18,23H6Q4,23 4,21V3Q4,1 6,1Z M6,4H18V20H6Z ")
}
private val landscapeLock by lazy {
    lockedScreen("LandscapeLock", "M3,4H21Q23,4 23,6V18Q23,20 21,20H3Q1,20 1,18V6Q1,4 3,4Z M4,6H20V18H4Z ")
}

internal val ReaderScreenOrientationMode.controlIcon: ImageVector get() = when (this) {
    ReaderScreenOrientationMode.FOLLOW_SYSTEM -> SharedReaderIcons.ScreenRotation
    ReaderScreenOrientationMode.PORTRAIT -> portraitLock
    ReaderScreenOrientationMode.LANDSCAPE -> landscapeLock
}

// A single catalogue for both entry points. Only the live reader supplies
// callbacks, transient values and state-dependent icons.
private val controlIcons: Map<Control, () -> ImageVector> = mapOf(
    ReaderTool.READING_MODE.control to { SharedReaderIcons.MenuBook },
    ReaderTool.BRIGHTNESS.control to { SharedReaderIcons.Contrast },
    ReaderTool.KEEP_SCREEN_ON.control to { SharedReaderIcons.KeepScreenOn },
    ReaderTool.AUTO_SCROLL.control to { SharedReaderIcons.AutoScroll },
    ReaderTool.VISUAL_OPTIONS.control to { SharedReaderIcons.PageLayout },
    spreadControl to { SharedReaderIcons.PageSpread },
    ReaderTool.BOOK_REPLACEMENTS.control to { Icons.Default.SwapHoriz },
    ReaderTool.FILE_INFO.control to { Icons.Default.Info },
    ReaderTool.SEARCH.control to { Icons.Default.Search },
    ReaderTool.FORMAT.control to { SharedReaderIcons.FormatSize },
    ReaderTool.PERCEPTION_LINES.control to { SharedReaderIcons.PerceptionLines },
    ReaderTool.TOC.control to { SharedReaderIcons.Chapters },
    ReaderTool.DICTIONARY.control to { SharedReaderIcons.ExternalApps },
    ReaderTool.AI_FEATURES.control to { SharedReaderIcons.Ai },
    ReaderTool.BOOKMARK.control to { Icons.Filled.BookmarkBorder },
    ReaderTool.SCREEN_ORIENTATION.control to { SharedReaderIcons.ScreenRotation },
    ReaderTool.TTS_CONTROLS.control to { SharedReaderIcons.TextToSpeech },
    gesturesControl to { SharedReaderIcons.TouchApp },
    rsvpControl to { SharedReaderIcons.RsvpSpeedRead },
)

internal val readerControls = controlIcons.keys.toList()
internal fun Control.editorIcon() = controlIcons.getValue(this).invoke()

internal class ReaderControls(context: Context) {
    private val store = ControlStore(context)
    private val imported = if (hasLegacyControls(context)) {
        epubReaderToolbarPreferences(loadHiddenTools(context), loadToolOrder(context), loadBottomTools(context))
    } else null
    val legacy = imported ?: io.github.fpqc.doxa.shared.ReaderToolbarPreferences()
    var layout by mutableStateOf(store.loadReaderLayout(imported))
        private set

    fun observe() = store.observe { layout = store.loadReaderLayout(imported) }

    fun save(next: ControlLayout) {
        store.save(next)
        layout = next
    }
}

@Composable
internal fun rememberReaderControls(context: Context): ReaderControls {
    val state = remember(context) { ReaderControls(context) }
    DisposableEffect(state) {
        val unsubscribe = state.observe()
        onDispose { unsubscribe() }
    }
    return state
}

internal fun settingsPanel(layout: ControlLayout, aiAvailable: Boolean, labelFor: (Int) -> String): ControlPanel {
    val entries = readerControls.filter { aiAvailable || it != ReaderTool.AI_FEATURES.control }.associateWith { key ->
        val label = when (key) {
            gesturesControl -> R.string.reader_gestures
            rsvpControl -> R.string.menu_rsvp_speed_read
            spreadControl -> R.string.visual_options_epub_page_spread
            else -> requireNotNull(ReaderTool.fromId(key.id)).titleRes
        }
        ReaderAction(key, labelFor(label), key.editorIcon(), click = {})
    }
    return ControlPanel(layout, entries)
}

internal val ControlPanel.placedCount: Int
    get() = entries.size - layout[Place.AVAILABLE].count { it in entries }

@Composable
internal fun SettingsControlEditor(panel: ControlPanel, controls: ReaderControls, close: () -> Unit) {
    ControlEditor(
        stringResource(R.string.settings_hub_reader_controls), panel, rememberBarSpace(),
        close = close, save = controls::save,
    )
}

package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.shared.ui.SharedReaderIcons

// A single catalogue for both entry points. Only the live reader supplies
// callbacks, transient values and state-dependent icons.
private val controlIcons: Map<Control, () -> ImageVector> = mapOf(
    ReaderTool.READING_MODE.control to { SharedReaderIcons.MenuBook },
    ReaderTool.BRIGHTNESS.control to { SharedReaderIcons.Contrast },
    ReaderTool.KEEP_SCREEN_ON.control to { SharedReaderIcons.KeepScreenOn },
    ReaderTool.AUTO_SCROLL.control to { SharedReaderIcons.AutoScroll },
    ReaderTool.VISUAL_OPTIONS.control to { Icons.Default.Visibility },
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
        val label = if (key == gesturesControl) R.string.reader_gestures else requireNotNull(ReaderTool.fromId(key.id)).titleRes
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

package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.isModBuild
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.fpqc.doxa.shared.ui.*

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import io.github.fpqc.doxa.ReaderScreenOrientationMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.shared.ReaderMotionPolicy
import io.github.fpqc.doxa.shared.ReaderSearchState as SearchState
import io.github.fpqc.doxa.areReaderAiFeaturesEnabled
import io.github.fpqc.doxa.androidSharedStringResolver
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import io.github.fpqc.doxa.shared.ReaderHiddenToolsDefaultsVersion
import io.github.fpqc.doxa.shared.ReaderToolbarPreferences
import io.github.fpqc.doxa.shared.ui.LocalSharedStringResolver
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubToolbarTools
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubTopBar
import io.github.fpqc.doxa.shared.ui.SharedReaderIcons
import io.github.fpqc.doxa.shared.ui.SharedReaderBarEdge
import io.github.fpqc.doxa.shared.ui.SharedReaderBarVisibility
import io.github.fpqc.doxa.paginatedreader.EpubPageSpread
import io.github.fpqc.doxa.paginatedreader.PaginationProgress
import io.github.fpqc.doxa.shared.ui.SharedMobileAutoScrollControls
import io.github.fpqc.doxa.shared.ui.SharedMobileAutoScrollHelpLabels
import io.github.fpqc.doxa.shared.ui.SharedMobileAutoScrollLabels
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubScrubBubble
import io.github.fpqc.doxa.shared.ui.SharedEpubSliderMarkerHeight
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubSlider
import io.github.fpqc.doxa.tts.ReaderTtsOverlaySize

typealias ReaderTool = io.github.fpqc.doxa.shared.ReaderTool

val ReaderTool.titleRes: Int
    @StringRes get() = when (this) {
        ReaderTool.DICTIONARY -> R.string.settings_hub_lookup
        ReaderTool.THEME -> R.string.tooltip_theme_desc
        ReaderTool.BRIGHTNESS -> R.string.tool_brightness
        ReaderTool.SLIDER -> R.string.tool_navigation_slider
        ReaderTool.TOC -> R.string.content_desc_table_of_contents
        ReaderTool.FORMAT -> R.string.content_desc_text_formatting
        ReaderTool.SEARCH -> R.string.action_search
        ReaderTool.AI_FEATURES -> R.string.ai_features_title
        ReaderTool.TTS_CONTROLS -> R.string.action_read_aloud
        ReaderTool.FILE_INFO -> R.string.file_information
        ReaderTool.READING_MODE -> R.string.tool_reading_mode
        ReaderTool.BOOKMARK -> R.string.content_desc_bookmark
        ReaderTool.TAP_TO_TURN -> R.string.menu_tap_to_turn_pages
        ReaderTool.VOLUME_SCROLL -> R.string.menu_volume_button_scrolling
        ReaderTool.PAGE_TURN_ANIM -> R.string.menu_realistic_page_turns
        ReaderTool.KEEP_SCREEN_ON -> R.string.menu_keep_screen_on
        ReaderTool.VISUAL_OPTIONS -> R.string.settings_hub_reader_visual
        ReaderTool.SCREEN_ORIENTATION -> R.string.menu_screen_orientation
        ReaderTool.PERCEPTION_LINES -> R.string.menu_perception_lines
        ReaderTool.AUTO_SCROLL -> R.string.menu_auto_scroll
        ReaderTool.TTS_SETTINGS -> R.string.menu_tts_settings
        ReaderTool.TTS_REPLACEMENTS -> R.string.menu_tts_word_replacements
        ReaderTool.BOOK_REPLACEMENTS -> R.string.reader_replacements
    }

// Legacy placements use the shared toolbar catalogue to distinguish hidden tools from unused actions.
internal val epubToolbarTools: Set<ReaderTool> = SharedMobileEpubToolbarTools

internal fun defaultReaderHiddenTools(): Set<String> = buildSet {
    add(ReaderTool.SCREEN_ORIENTATION.name)
    add(ReaderTool.BRIGHTNESS.name)
    add(ReaderTool.PERCEPTION_LINES.name)
    if (isModBuild) {
        add(ReaderTool.SLIDER.name)
        add(ReaderTool.THEME.name)
        add(ReaderTool.DICTIONARY.name)
        add(ReaderTool.TOC.name)
        add(ReaderTool.AI_FEATURES.name)
    }
}

internal fun defaultReaderToolOrder(): List<ReaderTool> {
    if (!isModBuild) return ReaderTool.entries.toList()
    val toolbar = listOf(
        ReaderTool.SEARCH, ReaderTool.FORMAT, ReaderTool.TTS_CONTROLS, ReaderTool.THEME,
        ReaderTool.SLIDER, ReaderTool.DICTIONARY, ReaderTool.TOC, ReaderTool.BRIGHTNESS,
        ReaderTool.AI_FEATURES, ReaderTool.SCREEN_ORIENTATION, ReaderTool.PERCEPTION_LINES,
    )
    return toolbar + ReaderTool.entries.filterNot { it in toolbar }
}

internal fun defaultReaderBottomTools(): Set<String> {
    if (isModBuild) return emptySet()
    return ReaderTool.entries.filter { it.category == "Bottom Bar" }.map { it.name }.toSet()
}

/**
 * Android's reader preferences are flat `SharedPreferences` keyed by tool *name*
 * (`ReaderTool.name`), while [ReaderToolbarPreferences] - the model the shared bars render from - is
 * keyed by id. This is the only conversion between the two spellings, so a name/id mismatch cannot
 * hide inside a composable.
 *
 * `hiddenToolsDefaultsVersion` is pinned to the current version on purpose: Android's own preference
 * layer has already applied its migrations by the time the reader composes, and re-running shared's
 * upgrade would re-hide tools the reader deliberately restored.
 */
internal fun epubReaderToolbarPreferences(
    hiddenTools: Set<String>,
    toolOrder: List<ReaderTool>,
    bottomTools: Set<String>,
): ReaderToolbarPreferences = ReaderToolbarPreferences(
    hiddenToolIds = hiddenTools.mapNotNullTo(mutableSetOf()) { ReaderTool.fromId(it)?.id },
    toolOrder = toolOrder,
    bottomToolIds = bottomTools.mapNotNullTo(mutableSetOf()) { ReaderTool.fromId(it)?.id },
    hiddenToolsDefaultsVersion = ReaderHiddenToolsDefaultsVersion,
).sanitized()

// The active bar and bottom row share one action catalogue for this composition.
@Composable
internal fun EpubReaderTopBar(
    controls: ReaderControls,
    prefs: EpubReaderReadingPrefsState,
    dictTools: EpubReaderDictionaryToolsState,
    sheets: EpubReaderSheets,
    isVisible: Boolean,
    searchState: SearchState,
    bookTitle: String,
    currentRenderMode: RenderMode,
    bookmark: EpubBookmarkPlacement.Control,
    isTtsActive: Boolean,
    /** Hide narration for books without media overlays. */
    narration: EpubNarration? = null,
    onNavigateBack: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onChangeRenderMode: (RenderMode) -> Unit,
    onStartAutoScroll: () -> Unit,
    onOpenDrawer: () -> Unit,
    onToggleFormat: () -> Unit,
    onToggleSearch: () -> Unit,
    onOpenAiHub: () -> Unit,
    onToggleTts: () -> Unit,
    onToggleMediaOverlay: () -> Unit = {},
    /** Stable status bar height, painted inside the bar. */
    topInset: Dp = 0.dp,
    /** Inset already reserved by the host. Lift the bar by this amount. */
    hostTopInset: Dp = 0.dp,
    modifier: Modifier = Modifier,
    onToggleReflow: (() -> Unit)? = null,
    onDeleteReflow: (() -> Unit)? = null,
    readerMotionPolicy: ReaderMotionPolicy = ReaderMotionPolicy(),
    /** The reflow reader's tab strip, painted as a second band of this same chrome. */
    tabStrip: (@Composable () -> Unit)? = null,
    bookSearch: @Composable () -> Unit,
    onStartRsvp: () -> Unit = {},
): ControlPanel {
    val context = LocalContext.current
    val isMediaOverlayActive = narration?.active == true
    var showShade by remember { mutableStateOf(false) }
    val paged = currentRenderMode == RenderMode.PAGINATED
    val mode = readerModeLabel(paged, prefs.rightToLeftPagination)
    var picker by remember { mutableStateOf<Control?>(null) }
    val actions = readerActions(
        prefs, dictTools, sheets, bookmark, isTtsActive, onStartAutoScroll, onOpenDrawer, onToggleFormat,
        onToggleSearch, onOpenAiHub, onToggleTts, onStartRsvp, context, mode, isMediaOverlayActive,
    ) { picker = it }
    val entries = modeAwareActions(actions, paged, isTtsActive, onChangeRenderMode)
    ToolPicker(prefs, onChangeRenderMode, mode, paged, picker, { picker = null })
    val space = rememberBarSpace(narration != null)
    val layout = controls.layout.available(entries.keys)
    val panel = ControlPanel(layout.fit(space), entries)
    ReaderShade(
        prefs, dictTools, sheets, isVisible, searchState, onOpenAppSettings, topInset, onToggleReflow,
        onDeleteReflow, readerMotionPolicy, context, panel, showShade,
    ) { showShade = false }
    ReaderToolbar(
        sheets, isVisible, searchState, bookTitle, narration, onNavigateBack, onToggleMediaOverlay,
        topInset, hostTopInset, modifier, readerMotionPolicy, tabStrip, bookSearch, context, panel, paged,
        isMediaOverlayActive,
    ) { showShade = true }
    if (dictTools.showCustomizeToolsSheet) {
        // Editing must preserve tools hidden by availability or moved for this screen width.
        ControlEditor(
            bookTitle, panel.copy(layout = controls.layout), space,
            close = { dictTools.showCustomizeToolsSheet = false },
            save = controls::save,
        )
    }
    return panel
}

@Composable
private fun readerActions(
    prefs: EpubReaderReadingPrefsState,
    dictTools: EpubReaderDictionaryToolsState,
    sheets: EpubReaderSheets,
    bookmark: EpubBookmarkPlacement.Control,
    isTtsActive: Boolean,
    onStartAutoScroll: () -> Unit,
    onOpenDrawer: () -> Unit,
    onToggleFormat: () -> Unit,
    onToggleSearch: () -> Unit,
    onOpenAiHub: () -> Unit,
    onToggleTts: () -> Unit,
    onStartRsvp: () -> Unit,
    context: android.content.Context,
    mode: Int,
    isMediaOverlayActive: Boolean,
    pick: (Control) -> Unit,
): List<ReaderAction> {
    val aiAvailable = areReaderAiFeaturesEnabled(context)
    val orientation = prefs.screenOrientationMode
    val spread = prefs.pageSpreadMode
    val perceptionLinesVisible = prefs.perceptionLines.enabled
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    return buildList {
        fun addTool(
            tool: ReaderTool,
            icon: ImageVector = tool.control.editorIcon(),
            label: Int = tool.titleRes,
            value: Int? = null,
            enabled: Boolean = true,
            checked: Boolean? = null,
            active: Boolean = checked == true,
            hold: (() -> Unit)? = null,
            holdLabel: Int = R.string.menu_tts_settings,
            click: () -> Unit,
        ) {
            add(ReaderAction(tool.control, context.getString(label), icon, value?.let { context.getString(it) },
                enabled, checked, active, hold, holdLabel, click = click))
        }
        addTool(ReaderTool.READING_MODE, value = mode, enabled = !isTtsActive) {
            pick(ReaderTool.READING_MODE.control)
        }
        addTool(ReaderTool.BRIGHTNESS, click = { sheets.open(EpubSheet.Brightness) })
        addTool(ReaderTool.SCREEN_ORIENTATION, orientation.controlIcon, value = when (orientation) {
            ReaderScreenOrientationMode.FOLLOW_SYSTEM -> R.string.app_theme_mode_system
            ReaderScreenOrientationMode.PORTRAIT -> R.string.reader_locked_portrait
            ReaderScreenOrientationMode.LANDSCAPE -> R.string.reader_locked_landscape
        }, checked = orientation.isLocked,
            hold = { prefs.showScreenOrientationSheet = true }, holdLabel = R.string.menu_screen_orientation) {
            prefs.changeScreenOrientationMode(orientation.toggled(landscape))
        }
        add(ReaderAction(spreadControl, context.getString(R.string.visual_options_epub_page_spread),
            spreadControl.editorIcon(), context.getString(spread.choiceLabel),
            hold = { prefs.showSpreadSettings = true }, holdLabel = R.string.visual_options_epub_page_spread) {
            pick(spreadControl)
        })
        add(ReaderAction(gesturesControl, context.getString(R.string.reader_gestures), gesturesControl.editorIcon()) {
            pick(gesturesControl)
        })
        addTool(ReaderTool.KEEP_SCREEN_ON, checked = prefs.keepScreenOn) {
            prefs.changeKeepScreenOn(!prefs.keepScreenOn)
        }
        addTool(ReaderTool.BOOKMARK, if (bookmark.selected) Icons.Filled.Bookmark else ReaderTool.BOOKMARK.control.editorIcon(),
            checked = bookmark.selected, click = bookmark.toggle)
        addTool(ReaderTool.AUTO_SCROLL, enabled = !isTtsActive,
            click = onStartAutoScroll)
        add(ReaderAction(rsvpControl, context.getString(R.string.menu_rsvp_speed_read),
            rsvpControl.editorIcon(), enabled = !isTtsActive && !isMediaOverlayActive, click = onStartRsvp))
        addTool(ReaderTool.VISUAL_OPTIONS, click = { prefs.showVisualOptionsSheet = true })
        addTool(ReaderTool.BOOK_REPLACEMENTS, click = { sheets.open(EpubSheet.Replacements) })
        addTool(ReaderTool.FILE_INFO, click = { sheets.open(EpubSheet.FileInfo) })
        addTool(ReaderTool.SEARCH, click = onToggleSearch)
        addTool(ReaderTool.FORMAT, click = onToggleFormat)
        addTool(ReaderTool.TTS_CONTROLS, if (isTtsActive) Icons.Default.Stop else ReaderTool.TTS_CONTROLS.control.editorIcon(),
            label = if (isTtsActive) R.string.menu_stop_reading else ReaderTool.TTS_CONTROLS.titleRes,
            active = isTtsActive, hold = { sheets.open(EpubSheet.SpeechFromTools) }, click = onToggleTts)
        addTool(ReaderTool.PERCEPTION_LINES,
            value = if (perceptionLinesVisible) R.string.qs_on else R.string.qs_off,
            active = perceptionLinesVisible, click = { prefs.showPerceptionLinesSheet = true })
        addTool(ReaderTool.TOC, click = onOpenDrawer)
        addTool(ReaderTool.DICTIONARY, click = { dictTools.showDictionarySettingsSheet = true })
        if (aiAvailable) addTool(ReaderTool.AI_FEATURES, click = onOpenAiHub)
    }
}

@Composable
private fun ToolPicker(
    prefs: EpubReaderReadingPrefsState,
    onChangeRenderMode: (RenderMode) -> Unit,
    mode: Int,
    paged: Boolean,
    picker: Control?,
    close: () -> Unit,
) {
    when (picker) {
        spreadControl -> ControlPicker(R.string.visual_options_epub_page_spread, prefs.pageSpreadMode.choiceLabel,
            spreadChoices.map { it.choiceLabel }, { close() }) { label ->
            prefs.changePageSpreadMode(spreadChoices.first { it.choiceLabel == label })
        }
        gesturesControl -> ReaderGestures(paged, prefs.tapToNavigateEnabled, prefs.volumeScrollEnabled,
            prefs::changeTapToNavigate, prefs::changeVolumeScroll) { close() }
        ReaderTool.READING_MODE.control -> ReadingModePicker(mode, onChangeRenderMode, prefs::changeRightToLeft) { close() }
    }
}

@Composable
private fun ReaderShade(
    prefs: EpubReaderReadingPrefsState,
    dictTools: EpubReaderDictionaryToolsState,
    sheets: EpubReaderSheets,
    isVisible: Boolean,
    searchState: SearchState,
    onOpenAppSettings: () -> Unit,
    topInset: Dp,
    onToggleReflow: (() -> Unit)?,
    onDeleteReflow: (() -> Unit)?,
    readerMotionPolicy: ReaderMotionPolicy,
    context: android.content.Context,
    panel: ControlPanel,
    showShade: Boolean,
    close: () -> Unit,
) {
    if (showShade && isVisible && !searchState.isSearchActive) {
        val extras = buildList {
            onToggleReflow?.let {
                add(ReaderAction(Control("reflow"), context.getString(R.string.revert_to_original), Icons.Default.FileOpen, click = it))
            }
            onDeleteReflow?.let {
                add(ReaderAction(Control("delete_reflow"), context.getString(R.string.menu_delete_text_view), Icons.Default.Delete, click = it))
            }
        }
        QuickShade(panel, extras, topInset + SharedReaderEpubTopBarHeight,
            readerMotionPolicy.durationMillis(210), { close() }, { dictTools.showCustomizeToolsSheet = true }, onOpenAppSettings,
            brightnessTile = {
                ShadeBrightness(prefs.brightness, prefs::changeBrightness) { close(); sheets.open(EpubSheet.Brightness) }
            })
    }
}

@Composable
private fun ReaderToolbar(
    sheets: EpubReaderSheets,
    isVisible: Boolean,
    searchState: SearchState,
    bookTitle: String,
    narration: EpubNarration?,
    onNavigateBack: () -> Unit,
    onToggleMediaOverlay: () -> Unit,
    topInset: Dp,
    hostTopInset: Dp,
    modifier: Modifier,
    readerMotionPolicy: ReaderMotionPolicy,
    tabStrip: (@Composable () -> Unit)?,
    bookSearch: @Composable () -> Unit,
    context: android.content.Context,
    panel: ControlPanel,
    paged: Boolean,
    isMediaOverlayActive: Boolean,
    open: () -> Unit,
) {
    EpubTopBarVisibility(
        isVisible, if (paged) topInset else 0.dp, readerMotionPolicy,
        modifier.offset(y = -hostTopInset),
    ) {
        CompositionLocalProvider(
            LocalSharedStringResolver provides androidSharedStringResolver(context)
        ) {
            SharedMobileEpubTopBar(
                title = bookTitle,
                barActions = { BarActions(panel.at(Place.TOP)) },
                titleFileInfoLabel = context.getString(ReaderTool.FILE_INFO.titleRes),
                topInset = topInset,
                onOpenShade = open,
                onBack = onNavigateBack,
                onFileInfo = { sheets.open(EpubSheet.FileInfo) },
                hasMediaOverlayNarration = narration != null,
                isMediaOverlayActive = isMediaOverlayActive,
                onToggleMediaOverlay = onToggleMediaOverlay,
                isSearchActive = searchState.isSearchActive,
                searchContent = { bookSearch() },
                tabStrip = tabStrip,
            )
        }
    }
}

// The overview backdrop starts below the status inset. Slide only the tool rows
// across that boundary so the toolbar surface covers the inset throughout its fade.
@Composable
internal fun EpubTopBarVisibility(
    visible: Boolean, inset: Dp, policy: ReaderMotionPolicy, modifier: Modifier,
    content: @Composable () -> Unit,
) {
    val fixed = with(LocalDensity.current) { inset.roundToPx() }
    val duration = if (fixed > 0) 220 else 200
    val offset = { height: Int -> (fixed - height).coerceAtMost(0) }
    AnimatedVisibility(
        visible = visible,
        enter = if (policy.animationsEnabled) slideInVertically(tween(duration), offset) + fadeIn(tween(duration))
            else androidx.compose.animation.EnterTransition.None,
        exit = if (policy.animationsEnabled) slideOutVertically(tween(duration), offset) + fadeOut(tween(duration))
            else androidx.compose.animation.ExitTransition.None,
        modifier = modifier,
    ) { content() }
}

@Composable
internal fun EpubReaderBottomBar(
    isVisible: Boolean,
    panel: ControlPanel,
    bottomInset: Dp,
    modifier: Modifier,
    readerMotionPolicy: ReaderMotionPolicy,
) {
    val actions = panel.at(Place.BOTTOM)
    if (actions.isEmpty()) return
    SharedReaderBarVisibility(
        visible = isVisible,
        edge = SharedReaderBarEdge.BOTTOM,
        motionPolicy = readerMotionPolicy,
        modifier = modifier,
    ) {
        SharedReaderToolbarSurface(
            height = SharedReaderEpubBottomBarHeight + bottomInset,
            edge = SharedReaderBarEdge.BOTTOM,
        ) {
            SharedEpubBottomToolbarRow { BarActions(actions) }
        }
    }
}

private data class EpubSliderFrame(
    val page: EpubSliderBookPage,
    val overview: Boolean,
    val returnPage: Int?,
    val returnImage: androidx.compose.ui.graphics.ImageBitmap?,
    val bookmarks: List<Int>,
)

/**
 * Android adapter over the shared page slider.
 *
 * The bar, steppers, insets, slider geometry and accessibility labels (`desktop_previous_page` /
 * `desktop_next_page`) live once in [SharedMobileEpubSlider]; Android keeps only the host-owned
 * visibility animation (`AnimatedVisibility` + [ReaderMotionPolicy]) and translates between its own
 * 1-based spread-step space and the shared widget's 0-based book-page space.
 *
 * The conversion is identity unless a two-page spread is in play. That matters beyond paginated
 * mode: native vertical reading and per-chapter scroll each carry their own page total in
 * [totalPages], and the shared `EpubPageSpread.spreadToBookPage` helper *clamps* to the book
 * paginator's count, so feeding it the wrong total there would pin the thumb to page 0.
 *
 * [sliderCurrentPage] is the committed step, never the live scrub position: the wrapper feeds scrub
 * updates out through [onScrub] only, so the shared widget keeps its own thumb state and the two
 * cannot fight (see the caller's `scrubStep`).
 */
@Composable
internal fun EpubReaderPageSlider(
    returnPage: Int? = null,
    returnImage: androidx.compose.ui.graphics.ImageBitmap? = null,
    onOverviewBookmark: ((Int) -> Unit)? = null,
    overviewOpen: Boolean = false,
    bookmarkPages: List<Int> = emptyList(),
    showBookPageCount: Boolean,
    onOpenChapters: () -> Unit,
    isVisible: Boolean,
    totalPages: Int,
    sliderCurrentPage: Float,
    progress: PaginationProgress? = null,
    isTwoPageSpread: Boolean,
    totalBookPageCount: Int,
    onScrub: (Float) -> Unit,
    onJumpToPage: (Int) -> Unit,
    onScrubFinished: () -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = Color.Unspecified,
    inactiveColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    readerMotionPolicy: ReaderMotionPolicy = ReaderMotionPolicy(),
    previewIntervalMillis: Int = rememberEbookGestureSettings().value.previewMillis,
) {
    val current = epubSliderBookPage(
        totalPages = totalPages,
        sliderCurrentPage = sliderCurrentPage,
        isTwoPageSpread = isTwoPageSpread,
        totalBookPageCount = totalBookPageCount,
    )
    val stepForBookPage = { bookPage: Int ->
        epubSliderStepForBookPage(bookPage, isTwoPageSpread, totalBookPageCount)
    }

    // Freeze the outgoing mode too. Counts can finish during the exit zoom.
    var lastProgress by remember { mutableStateOf<PaginationProgress?>(null) }
    if (isVisible) SideEffect { lastProgress = progress }
    val visibleProgress = if (isVisible) progress else lastProgress
    // The progress label and track leave as one strip in time with the page zoom.
    // The interactive slider keeps its short travel so the thumb is never clipped.
    val travel = with(LocalDensity.current) { 12.dp.roundToPx() }
    AnimatedVisibility(
        visible = isVisible,
        enter = when {
            !readerMotionPolicy.animationsEnabled -> androidx.compose.animation.EnterTransition.None
            visibleProgress != null -> slideInVertically(tween(220)) { it }
            else -> slideInVertically(tween(200)) { travel } + fadeIn(tween(200))
        },
        exit = when {
            !readerMotionPolicy.animationsEnabled -> androidx.compose.animation.ExitTransition.None
            visibleProgress != null -> slideOutVertically(tween(220)) { it }
            else -> slideOutVertically(tween(200)) { travel } + fadeOut(tween(200))
        },
        // The slide is translated inside the padded slot. Never paint the count over
        // the page-info row or system navigation area during entry or dismissal.
        modifier = modifier.clipToBounds()
    ) {
        // The host clears overview and its return target on the first exit frame.
        // Keep the last visible mapping until disposal, including packed bookmark positions.
        val live = EpubSliderFrame(current, overviewOpen, returnPage, returnImage, bookmarkPages)
        var lastVisible by remember { mutableStateOf(live) }
        if (isVisible) SideEffect { lastVisible = live }
        val frame = if (isVisible) live else lastVisible
        // While counting, the track hides its markers. Reuse that fixed space
        // once per viewport, outside the pages and their measurement path.
        if (visibleProgress != null) {
            Box(Modifier.fillMaxWidth().height(SharedEpubSliderMarkerHeight), contentAlignment = Alignment.Center) {
                Text(paginationLabel(visibleProgress), style = MaterialTheme.typography.labelMedium, color = contentColor)
            }
        }
        SharedMobileEpubSlider(
            progress = visibleProgress?.let { { it.fraction } },
            useTouchSlop = frame.overview,
            previewIntervalMillis = previewIntervalMillis,
            overview = frame.overview,
            returnPage = frame.returnPage,
            returnImage = frame.returnImage,
            onBookmarkSelected = onOverviewBookmark ?: { page -> onJumpToPage(stepForBookPage(page)) },
            bookmarkPages = frame.bookmarks,
            showBookPageCount = showBookPageCount,
            leadingContent = {
                IconButton(onClick = onOpenChapters, modifier = Modifier.size(if (frame.overview) 48.dp else 40.dp)) {
                    Icon(
                        SharedReaderIcons.Chapters,
                        contentDescription = stringResource(R.string.content_desc_chapters_menu),
                        tint = if (contentColor == Color.Unspecified) MaterialTheme.colorScheme.onSurface else contentColor,
                    )
                }
            },
            pageIndex = frame.page.pageIndex,
            pageCount = frame.page.pageCount,
            isTwoPageSpread = isTwoPageSpread,
            activeColor = if (activeColor == Color.Unspecified) {
                MaterialTheme.colorScheme.primary
            } else {
                activeColor
            },
            inactiveColor = if (inactiveColor == Color.Unspecified) {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                inactiveColor
            },
            contentColor = if (contentColor == Color.Unspecified) {
                MaterialTheme.colorScheme.onSurface
            } else {
                contentColor
            },
            onPageSelected = { bookPage -> onJumpToPage(stepForBookPage(bookPage)) },
            onScrubPositionChange = { bookPage ->
                if (bookPage == null) {
                    onScrubFinished()
                } else {
                    onScrub(stepForBookPage(bookPage).toFloat())
                }
            },
        )
    }
}

// --- Helpers moved from Screen ---

/**
 * Android adapter over the shared scrub readout.
 *
 * The bubble's surface, icon and type scale live once in
 * [SharedMobileEpubScrubBubble]; only the localized `page_of_format` label stays
 * here. The full-screen, touch-swallowing Box stays Android-side because the
 * shared bubble is deliberately unpositioned, and the shared
 * `SharedReaderIcons.Slider` is byte-identical to `R.drawable.slider`.
 */
@Composable
fun PageScrubbingAnimation(currentPage: Int, totalPages: Int) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {},
        contentAlignment = Alignment.Center
    ) {
        SharedMobileEpubScrubBubble(
            label = stringResource(R.string.page_of_format, currentPage, totalPages)
        )
    }
}

/**
 * Android adapter over the shared auto-scroll surface.
 *
 * Layout, sizes, icons, colours and animation live once in
 * [SharedMobileAutoScrollControls]; only the localized labels stay here. The
 * Android reader composes without a `LocalSharedStringResolver`, so a shared
 * `readerString` lookup would render English inside an otherwise translated
 * reader — hence the explicit [SharedMobileAutoScrollLabels] table, and hence
 * the Android-shaped callback names (`onPlayPauseToggle`, `onLocalModeToggle`)
 * this wrapper keeps for its two call sites (EpubReaderScreen, PdfViewerScreen).
 */
@Composable
fun AutoScrollControls(
    isPlaying: Boolean,
    onPlayPauseToggle: () -> Unit,
    speed: Float,
    minSpeed: Float,
    maxSpeed: Float,
    onSpeedChange: (Float) -> Unit,
    onMinSpeedChange: (Float) -> Unit,
    onMaxSpeedChange: (Float) -> Unit,
    onClose: () -> Unit,
    isCollapsed: Boolean,
    onCollapseChange: (Boolean) -> Unit,
    isMusicianMode: Boolean,
    onMusicianModeToggle: () -> Unit,
    useSlider: Boolean,
    onInputModeToggle: () -> Unit,
    isLocalMode: Boolean,
    onLocalModeToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    isTempPaused: Boolean = false,
    onScrollToTop: (() -> Unit)? = null,
    readerMotionPolicy: ReaderMotionPolicy = ReaderMotionPolicy(),
) {
    SharedMobileAutoScrollControls(
        labels = SharedMobileAutoScrollLabels(
            expand = stringResource(R.string.content_desc_expand),
            collapse = stringResource(R.string.content_desc_collapse),
            pause = stringResource(R.string.tooltip_tts_pause),
            play = stringResource(R.string.content_desc_start_playback),
            globalSpeed = stringResource(R.string.auto_scroll_global_speed),
            localSpeed = stringResource(R.string.auto_scroll_local_speed),
            selectMode = stringResource(R.string.content_desc_select_mode),
            appliesToAllFiles = stringResource(R.string.auto_scroll_applies_all_files),
            savedForThisFile = stringResource(R.string.auto_scroll_saved_for_file),
            scrollToTop = stringResource(R.string.action_scroll_to_top),
            enableMusicianMode = stringResource(R.string.content_desc_enable_musician_mode),
            disableMusicianMode = stringResource(R.string.content_desc_disable_musician_mode),
            swapControls = stringResource(R.string.content_desc_swap_controls),
            close = stringResource(R.string.action_close),
            min = stringResource(R.string.label_min),
            max = stringResource(R.string.label_max),
            slower = stringResource(R.string.content_desc_slower),
            faster = stringResource(R.string.content_desc_faster),
        ),
        helpLabels = SharedMobileAutoScrollHelpLabels(
            open = stringResource(R.string.auto_scroll_help),
            title = stringResource(R.string.auto_scroll_help_title),
            intro = stringResource(R.string.auto_scroll_help_intro),
            gotIt = stringResource(R.string.action_got_it),
            inputModeTitle = stringResource(R.string.auto_scroll_help_input_mode_title),
            musicianModeTitle = stringResource(R.string.auto_scroll_help_musician_title),
            expandCollapseDescription = stringResource(R.string.auto_scroll_help_expand_desc),
            playPauseDescription = stringResource(R.string.auto_scroll_help_play_desc),
            speedScopeDescription = stringResource(R.string.auto_scroll_help_speed_scope_desc),
            minMaxDescription = stringResource(R.string.auto_scroll_help_min_max_desc),
            inputModeDescription = stringResource(R.string.auto_scroll_help_input_mode_desc),
            speedStepDescription = stringResource(R.string.auto_scroll_help_speed_step_desc),
            scrollToTopDescription = stringResource(R.string.auto_scroll_help_scroll_top_desc),
            musicianDescription = stringResource(R.string.auto_scroll_help_musician_desc),
            closeDescription = stringResource(R.string.auto_scroll_help_close_desc),
        ),
        readerMotionPolicy = readerMotionPolicy,
        isPlaying = isPlaying,
        isTempPaused = isTempPaused,
        speed = speed,
        minSpeed = minSpeed,
        maxSpeed = maxSpeed,
        isLocalMode = isLocalMode,
        isMusicianMode = isMusicianMode,
        useSlider = useSlider,
        isCollapsed = isCollapsed,
        onPlayPause = onPlayPauseToggle,
        onSpeedChange = onSpeedChange,
        onMinSpeedChange = onMinSpeedChange,
        onMaxSpeedChange = onMaxSpeedChange,
        onScrollToTop = onScrollToTop,
        onMusicianModeToggle = onMusicianModeToggle,
        onInputModeToggle = onInputModeToggle,
        onCollapseChange = onCollapseChange,
        onLocalModeChange = onLocalModeToggle,
        onClose = onClose,
        modifier = modifier
    )
}

@Composable
internal fun CompactPlayerSizeButtons(
    size: ReaderTtsOverlaySize,
    onOverlaySizeChange: (ReaderTtsOverlaySize) -> Unit,
) {
    val isMicro = size == ReaderTtsOverlaySize.SMALL
    Row {
        IconButton(
            onClick = { onOverlaySizeChange(ReaderTtsOverlaySize.LARGE) },
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowUp,
                contentDescription = stringResource(R.string.content_desc_expand),
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(
            onClick = { onOverlaySizeChange(if (isMicro) ReaderTtsOverlaySize.MEDIUM else ReaderTtsOverlaySize.SMALL) },
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = if (isMicro) Icons.Default.KeyboardArrowLeft else Icons.Default.KeyboardArrowRight,
                contentDescription = stringResource(if (isMicro) R.string.content_desc_expand else R.string.content_desc_collapse),
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

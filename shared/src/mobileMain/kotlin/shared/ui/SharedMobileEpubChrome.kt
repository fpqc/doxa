package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Ai
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.Slider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ReaderTool
import io.github.fpqc.doxa.shared.ReaderToolbarPreferences
import io.github.fpqc.doxa.shared.ReaderCloudTtsState
import io.github.fpqc.doxa.shared.SharedReaderTtsAvailability
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderWordReplacementEngine
import io.github.fpqc.doxa.shared.ReaderWordReplacementRule
import io.github.fpqc.doxa.shared.currentTimestamp
import io.github.fpqc.doxa.shared.reader.ReaderReadingMode

/** Stable identifiers for the EPUB reader chrome (automation + accessibility). */
internal object SharedMobileEpubAxTags {
    const val TOP_BAR = "EpubTopBar"
    const val BOTTOM_BAR = "EpubBottomBar"
    const val BACK = "EpubBack"
    const val TITLE = "EpubTitle"
    const val MORE = "EpubMore"
    const val CONTENT = "EpubReaderContent"
    const val PAGE_INFO = "EpubPageInfo"

    /**
     * The narration toggle, present only for a book that has media overlays.
     *
     * Conditional rather than always-rendered because a book without a publisher's recording must
     * not show a button that does nothing, so a test has to assert on its presence, not its label.
     */
    const val MEDIA_OVERLAY = "EpubMediaOverlay"
}

/**
 * Blocking busy overlay: dims the reader background, swallows taps, and shows a
 * spinner with a caption. Android benchmark
 * (`epubreader/EpubReaderOverlayLayers.kt:60`).
 */
@Composable
fun SharedMobileEpubLoading(label: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.6f))
            .clickable(enabled = true) {},
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

@Composable
internal fun SharedMobileEpubError(
    message: String,
    onBack: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = readerString("action_back", "Back"),
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(28.dp)
        ) {
            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(48.dp))
            Text(readerString("epub_open_failed", "Could not open EPUB"), style = MaterialTheme.typography.titleMedium)
            Text(message, color = MaterialTheme.colorScheme.error)
            if (onBack != null) {
                Spacer(Modifier.height(6.dp))
                Button(onClick = onBack) {
                    Text(readerString("action_go_back", "Go Back"))
                }
            }
        }
    }
}

/**
 * The EPUB reader's top chrome - Android's benchmark bar, and now the only implementation.
 *
 * The host owns visibility (wrap it in [SharedReaderBarVisibility]), its sheets and its own
 * search UI ([searchContent]); everything inside - the back/title row, the tool buttons with
 * Android's tooltip and accessibility labels, the narration entry and the overflow menu - lives
 * here, so an item can only be added, gated or restyled once. Android's reader hosts it through the
 * thin adapter `EpubReaderControls.EpubReaderTopBar`, which maps its flat preferences onto
 * [ReaderToolbarPreferences] and installs `androidSharedStringResolver`; the shared hosts
 * (iOS/desktop) pass their sheet callbacks and resolve through their generated catalogs.
 *
 * Every label is a `readerString` lookup whose fallback is Android's own English text, so a host
 * that installs no [LocalSharedStringResolver] renders exactly the app's strings.
 */
@Composable
fun SharedMobileEpubTopBar(
    title: String,
    isBookmarked: Boolean,
    topTools: List<ReaderTool>,
    showMore: Boolean,
    onShowMoreChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onTheme: () -> Unit,
    onFormat: () -> Unit,
    onSearch: () -> Unit,
    onBookmark: () -> Unit,
    onVisualOptions: () -> Unit,
    onBrightness: () -> Unit,
    onOpenToc: () -> Unit,
    onOpenSlider: () -> Unit,
    onFileInfo: () -> Unit,
    onCustomizeTools: () -> Unit,
    onScreenOrientation: () -> Unit,
    onPerceptionLines: () -> Unit = {},
    perceptionLinesVisible: Boolean = false,
    onTtsSettings: () -> Unit,
    onTtsReplacements: () -> Unit,
    onBookReplacements: () -> Unit,
    onOpenDictionarySettings: () -> Unit,
    onOpenAiHub: () -> Unit = {},
    aiAvailable: Boolean = false,
    onExportAnnotations: (() -> Unit)? = null,
    /**
     * The reflow pair, present only for a reading opened from a PDF's extracted text view. They also
     * gate the two reflow sections, so a reader that cannot reflow never sees those rows.
     */
    onToggleReflow: (() -> Unit)? = null,
    onDeleteReflow: (() -> Unit)? = null,
    /**
     * Volume-key paging. Null where the platform cannot read the hardware keys at all (iOS), which is
     * also what drops the volume section - the same capability gate as [onToggleReflow].
     */
    onToggleVolumeScroll: ((Boolean) -> Unit)? = null,
    volumeScrollEnabled: Boolean = false,
    /** One row of the hidden-tools list; it is handed the callback that closes the menu. */
    hiddenToolItem: (@Composable (ReaderTool, () -> Unit) -> Unit)? = null,
    readingMode: ReaderReadingMode,
    rightToLeftPagination: Boolean,
    useNativeVerticalRenderer: Boolean = true,
    tapToNavigateEnabled: Boolean,
    pageTurnAnimationEnabled: Boolean,
    onReadingModeChange: (ReaderReadingMode) -> Unit,
    onUseNativeVerticalRendererChange: ((Boolean) -> Unit)? = null,
    onRightToLeftPaginationChange: (Boolean) -> Unit,
    onTapToNavigateChange: (Boolean) -> Unit,
    onPageTurnAnimationChange: (Boolean) -> Unit,
    toolbarPreferences: ReaderToolbarPreferences,
    localTtsState: SharedMobileEpubLocalTtsState,
    onLocalTtsToggle: () -> Unit,
    onLocalTtsStop: () -> Unit,
    cloudTtsState: ReaderCloudTtsState = ReaderCloudTtsState(),
    cloudTtsAvailable: Boolean = false,
    onCloudTtsToggle: () -> Unit = {},
    onCloudTtsStop: () -> Unit = {},
    /**
     * Whether read-aloud may start at all.
     *
     * [SharedReaderTtsAvailability.BLOCKED_BY_LISTEN] keeps the control visible but muted: a
     * listen session owns the audio, so starting speech would mean two voices. The press does
     * nothing and its label says why - the listen bar's stop button is the way to free it, and a
     * confirmation dialog on top of an answer the reader already made was one tap too many.
     */
    readAloudAvailability: SharedReaderTtsAvailability = SharedReaderTtsAvailability.AVAILABLE,
    keepScreenOn: Boolean,
    onKeepScreenOnChange: (Boolean) -> Unit,
    autoScroll: Boolean,
    onAutoScrollChange: (Boolean) -> Unit,
    /**
     * Whether this book narrates itself, and whether it is narrating right now.
     *
     * Android benchmark (`EpubReaderControls.kt:406`): the icon renders hardcoded, after the tool
     * loop and before the overflow button, rather than as a customizable [ReaderTool] - a book
     * either has a publisher's narration or it does not, so there is nothing for a reader to
     * arrange. Defaults keep a caller that predates the feature compiling.
     */
    hasMediaOverlayNarration: Boolean = false,
    isMediaOverlayActive: Boolean = false,
    onToggleMediaOverlay: () -> Unit = {},
    /**
     * The reader's tab strip, rendered as a second band of the same chrome.
     *
     * It sits inside the bar's surface group rather than in the page layout on purpose: the reflow
     * reader's pagination reserve must stay chrome-independent, so the strip paints over the page
     * exactly like the toolbars do. Hosts pass null while tabs are off or the set is empty.
     */
    tabStrip: (@Composable () -> Unit)? = null,
    barActions: (@Composable () -> Unit)? = null,
    titleFileInfoLabel: String? = null,
    /** Android benchmark: the slider tool turns primary while the page slider is up. */
    isSliderActive: Boolean = false,
    /**
     * Android benchmark (`SearchState` + `SearchTopBar`): while search is active the encounter's
     * back/title/tools row is replaced wholesale by [searchContent], which the host composes.
     */
    isSearchActive: Boolean = false,
    searchContent: (@Composable RowScope.() -> Unit)? = null,
    /**
     * How much system-bar space the bar must paint above its 55.dp tool row.
     *
     * The inset is *content* of the surface, not padding outside it: the bar has to cover the
     * status-bar strip with its own colour, otherwise the reader background shows through above
     * the chrome. Android passes its chrome-stable status-bar height; the shared host passes
     * `safeDrawing`'s top inset.
     */
    topInset: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    // The overflow sections dismiss themselves through this shared state, so the host's `showMore`
    // flag stays the source of truth for the popup and the two are mirrored instead of duplicated.
    val menuState = rememberSharedReaderOverflowMenuState()
    LaunchedEffect(showMore) {
        // Android parity: opening the menu collapses whatever nested section was left expanded, so a
        // reopen never resumes mid-list.
        if (showMore) menuState.open() else menuState.menuExpanded.value = false
    }
    LaunchedEffect(menuState.menuExpanded.value) {
        if (showMore && !menuState.menuExpanded.value) onShowMoreChange(false)
    }
    // Android benchmark (`EpubReaderControls`): every chrome button carries the same
    // text + description tooltip pair the app shipped before the bar was shared, and announces the
    // accessibility label the button used then. `Modifier.semantics { }` is not a composable scope,
    // so the labels are resolved here and reused inside the semantics blocks.
    val backText = readerString("tooltip_back", "Back")
    val backDescription = readerString("tooltip_back_desc", "Exit the reader and return to the home screen")
    val backContentDescription = readerString("action_back", "Back")
    val themeText = readerString("tooltip_theme", "Theme")
    val themeDescription = readerString("tooltip_theme_desc", "Theme Settings")
    // Android benchmark: the theme button's *description* is its accessibility label.
    val themeContentDescription = readerString("tooltip_theme_desc", "Theme Settings")
    val tocText = readerString("tooltip_toc", "Table of Contents")
    val tocDescription = readerString("tooltip_toc_desc", "Browse chapters and navigate to any section")
    val tocContentDescription = readerString("content_desc_chapters_menu", "Chapters Menu")
    val formatText = readerString("tooltip_format", "Text Format")
    val formatDescription = readerString(
        "tooltip_format_desc",
        "Adjust font, size, line height, alignment, and custom fonts"
    )
    val formatContentDescription = readerString("content_desc_text_formatting", "Text Formatting")
    val searchText = readerString("tooltip_search", "Search")
    val searchDescription = readerString("tooltip_search_desc", "Find any word or phrase in this book")
    val sliderText = readerString("tooltip_slider", "Page Slider")
    val sliderDescription = readerString(
        "tooltip_slider_desc",
        "Drag to jump quickly to any page in the document"
    )
    val sliderContentDescription = readerString("content_desc_navigate_slider", "Navigate with slider")
    val ttsBusy = localTtsState != SharedMobileEpubLocalTtsState.IDLE ||
        cloudTtsState.isLoading || cloudTtsState.isPlaying || cloudTtsState.isPaused
    val onReadAloudToggle = if (cloudTtsAvailable) onCloudTtsToggle else onLocalTtsToggle
    val onReadAloudStop = if (cloudTtsAvailable) onCloudTtsStop else onLocalTtsStop
    // Android benchmark (EpubReaderControls.kt:359-369): chrome TTS tap stops
    // the active session and shows a stop-X; pause/resume lives in the overlay.
    val readAloud = sharedReadAloudChromeState(
        localTtsState = localTtsState,
        cloudTtsState = cloudTtsState,
        cloudTtsAvailable = cloudTtsAvailable,
        availability = readAloudAvailability,
    )
    val brightnessText = readerString("reader_brightness_title", "Brightness")
    val brightnessDescription = readerString("reader_brightness_system_desc", "Follows the device brightness setting.")
    val orientationText = readerString("menu_screen_orientation", "Screen Orientation")
    val orientationDescription = readerString(
        "visual_options_screen_orientation_desc",
        "Choose whether the reader follows the system orientation or prefers portrait or landscape when Android allows it."
    )
    val dictionaryText = readerString("tooltip_dictionary", "Dictionary")
    val dictionaryDescription = readerString("tooltip_dictionary_desc", "Choose your preferred app for word lookups")
    val dictionaryContentDescription = readerString("content_desc_dictionary_settings", "Dictionary Settings")
    val aiText = readerString("tooltip_ai", "AI Features")
    val aiDescription = readerString("tooltip_ai_desc", "Summarize the current chapter or page using AI")
    val aiContentDescription = readerString("ai_features_title", "AI Features")
    val moreText = readerString("tooltip_more_options", "More Options")
    val moreDescription = readerString(
        "tooltip_more_options_desc",
        "Access reading mode, bookmarks, and advanced settings"
    )
    val moreContentDescription = readerString("content_desc_more_options", "More Options")
    val dismissMenu: () -> Unit = {
        menuState.hiddenToolsExpanded.value = false
        onShowMoreChange(false)
    }
    val defaultHiddenToolItem: @Composable (ReaderTool, () -> Unit) -> Unit = { tool, dismiss ->
        SharedReaderToolSheetRowItem(
            text = { Text(tool.title) },
            leadingIcon = { SharedEpubToolbarDragIcon(tool) },
            onClick = {
                when (tool) {
                    ReaderTool.THEME -> onTheme()
                    ReaderTool.TOC -> onOpenToc()
                    ReaderTool.FORMAT -> onFormat()
                    ReaderTool.SEARCH -> onSearch()
                    ReaderTool.SLIDER -> onOpenSlider()
                    ReaderTool.TTS_CONTROLS -> when {
                        readAloud.blocked -> Unit
                        readAloud.active -> onReadAloudStop()
                        else -> onLocalTtsToggle()
                    }
                    ReaderTool.BRIGHTNESS -> onBrightness()
                    ReaderTool.SCREEN_ORIENTATION -> onScreenOrientation()
                    ReaderTool.PERCEPTION_LINES -> onPerceptionLines()
                    ReaderTool.DICTIONARY -> onOpenDictionarySettings()
                    ReaderTool.AI_FEATURES -> onOpenAiHub()
                    else -> Unit
                }
                dismiss()
            }
        )
    }
    val sanitizedToolbarPreferences = toolbarPreferences.sanitized()
    // Android benchmark: only bar tools can be hidden into the menu; an overflow-category tool that
    // is hidden simply drops out of its own section.
    val hiddenToolbarTools = sharedEpubHiddenToolbarTools(
        toolOrder = sanitizedToolbarPreferences.toolOrder,
        hiddenToolNamesOrIds = sanitizedToolbarPreferences.hiddenToolIds,
    ).filter { tool -> tool != ReaderTool.AI_FEATURES || aiAvailable }
    val overflowSections = sharedEpubOverflowMenuSections(
        hiddenToolNamesOrIds = sanitizedToolbarPreferences.hiddenToolIds,
        hasHiddenToolbarTools = hiddenToolbarTools.isNotEmpty(),
        hasToggleReflow = onToggleReflow != null,
        hasDeleteReflow = onDeleteReflow != null,
        hasExportAnnotations = onExportAnnotations != null,
        supportsVolumeScroll = onToggleVolumeScroll != null,
    )
    val overflowState = SharedReaderEpubOverflowState(
        isBookmarked = isBookmarked,
        isTtsActive = ttsBusy,
        readingMode = readingMode,
        useNativeVerticalRenderer = useNativeVerticalRenderer,
        rightToLeftPagination = rightToLeftPagination,
        tapToNavigateEnabled = tapToNavigateEnabled,
        volumeScrollEnabled = volumeScrollEnabled,
        pageTurnAnimationEnabled = pageTurnAnimationEnabled,
        keepScreenOn = keepScreenOn,
        hiddenToolNamesOrIds = sanitizedToolbarPreferences.hiddenToolIds,
        toolOrder = sanitizedToolbarPreferences.toolOrder,
    )
    val overflowLabels = sharedReaderEpubOverflowLabels()
    val overflowCallbacks = SharedReaderEpubOverflowCallbacks(
        onCustomizeTools = onCustomizeTools,
        onReadingModeChange = onReadingModeChange,
        onUseNativeVerticalRendererChange = onUseNativeVerticalRendererChange,
        onRightToLeftPaginationChange = onRightToLeftPaginationChange,
        onToggleBookmark = onBookmark,
        onToggleTapToNavigate = onTapToNavigateChange,
        onToggleVolumeScroll = onToggleVolumeScroll,
        onTogglePageTurnAnimation = onPageTurnAnimationChange,
        onToggleKeepScreenOn = onKeepScreenOnChange,
        onOpenVisualOptions = onVisualOptions,
        onAutoScrollChange = onAutoScrollChange,
        onOpenBookReplacements = onBookReplacements,
        onOpenTtsSettings = onTtsSettings,
        onOpenTtsReplacements = onTtsReplacements,
        onExportAnnotations = onExportAnnotations,
        onOpenFileInfo = onFileInfo,
        onToggleReflow = onToggleReflow,
        onDeleteReflow = onDeleteReflow,
        // The overflow contract hands a row only its tool, because the renderer cannot know how a
        // host's menu closes. Both hosts' rows here need to close it, so the bar adapts them back to
        // that shape with its own dismissal (which is also what keeps Android's localized
        // HiddenEpubToolMenuItem working unchanged).
        hiddenToolItem = if (hiddenToolItem != null) {
            { tool: ReaderTool -> hiddenToolItem(tool, dismissMenu) }
        } else {
            { tool: ReaderTool -> defaultHiddenToolItem(tool, dismissMenu) }
        },
    )
    Column(modifier = modifier) {
        SharedReaderToolbarSurface(
            height = SharedReaderEpubTopBarHeight + topInset,
            edge = SharedReaderBarEdge.TOP,
            modifier = Modifier.testTag(SharedMobileEpubAxTags.TOP_BAR)
        ) {
            SharedEpubTopToolbarRow(topInset = topInset) {
                if (isSearchActive && searchContent != null) {
                    searchContent()
                } else {
                    SharedTooltipIconButton(
                        text = backText,
                        description = backDescription,
                        onClick = onBack,
                        modifier = Modifier.semantics { contentDescription = backContentDescription }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    ReaderBookTitle(title, titleFileInfoLabel, onFileInfo,
                        Modifier.weight(1f).testTag(SharedMobileEpubAxTags.TITLE))
                    if (barActions != null) barActions() else topTools.forEach { tool ->
                        // onSurface explicitly (slider/TTS active -> primary). Explicit tint
                        // keeps custom SharedReaderIcons visible on iOS even if
                        // LocalContentColor propagation differs; Menu/Search already worked
                        // because they are Material vectors, custom ones did not.
                        val inactiveTint = MaterialTheme.colorScheme.onSurface
                        when (tool) {
                            ReaderTool.THEME -> SharedTooltipIconButton(
                                text = themeText,
                                description = themeDescription,
                                onClick = onTheme,
                                modifier = Modifier.testTag("EpubTopTheme")
                                    .semantics { contentDescription = themeContentDescription }
                            ) {
                                Icon(SharedReaderIcons.Palette, contentDescription = null, tint = inactiveTint)
                            }
                            ReaderTool.TOC -> SharedTooltipIconButton(
                                text = tocText,
                                description = tocDescription,
                                onClick = onOpenToc,
                                modifier = Modifier.testTag("EpubTopToc")
                                    .semantics { contentDescription = tocContentDescription }
                            ) {
                                Icon(SharedReaderIcons.Chapters, contentDescription = null, tint = inactiveTint)
                            }
                            ReaderTool.FORMAT -> SharedTooltipIconButton(
                                text = formatText,
                                description = formatDescription,
                                onClick = onFormat,
                                modifier = Modifier.testTag("EpubTopFormat")
                                    .semantics { contentDescription = formatContentDescription }
                            ) {
                                Icon(SharedReaderIcons.FormatSize, contentDescription = null, tint = inactiveTint)
                            }
                            ReaderTool.SEARCH -> SharedTooltipIconButton(
                                text = searchText,
                                description = searchDescription,
                                onClick = onSearch,
                                modifier = Modifier.testTag("EpubTopSearch")
                                    .semantics { contentDescription = searchText }
                            ) {
                                Icon(Icons.Default.Search, contentDescription = null, tint = inactiveTint)
                            }
                            ReaderTool.SLIDER -> SharedTooltipIconButton(
                                text = sliderText,
                                description = sliderDescription,
                                onClick = onOpenSlider,
                                active = isSliderActive,
                                modifier = Modifier.testTag("EpubTopSlider")
                                    .semantics { contentDescription = sliderContentDescription }
                            ) {
                                Icon(
                                    SharedReaderIcons.Slider,
                                    contentDescription = null,
                                    tint = if (isSliderActive) MaterialTheme.colorScheme.primary else inactiveTint
                                )
                            }
                            ReaderTool.TTS_CONTROLS -> SharedTooltipIconButton(
                                text = readAloud.text,
                                description = readAloud.description,
                                onClick = {
                                    when {
                                        readAloud.blocked -> Unit
                                        readAloud.active -> onReadAloudStop()
                                        else -> onReadAloudToggle()
                                    }
                                },
                                active = readAloud.active,
                                modifier = Modifier.testTag("EpubTopTts")
                                    .semantics { contentDescription = readAloud.contentDescription }
                            ) {
                                Icon(
                                    readAloud.icon,
                                    contentDescription = null,
                                    tint = readAloud.tint(inactiveTint)
                                )
                            }
                            ReaderTool.BRIGHTNESS -> SharedTooltipIconButton(
                                text = brightnessText,
                                description = brightnessDescription,
                                onClick = onBrightness,
                                modifier = Modifier.testTag("EpubTopBrightness")
                                    .semantics { contentDescription = brightnessText }
                            ) {
                                Icon(SharedReaderIcons.Contrast, contentDescription = null, tint = inactiveTint)
                            }
                            ReaderTool.SCREEN_ORIENTATION -> SharedTooltipIconButton(
                                text = orientationText,
                                description = orientationDescription,
                                onClick = onScreenOrientation,
                                modifier = Modifier.testTag("EpubTopOrientation")
                                    .semantics { contentDescription = orientationText }
                            ) {
                                Icon(Icons.Default.ScreenRotation, contentDescription = null, tint = inactiveTint)
                            }
                            ReaderTool.PERCEPTION_LINES -> {
                                val linesText = readerString("menu_perception_lines", "Perception Lines")
                                val linesDescription = readerString(
                                    "menu_perception_lines_desc",
                                    "Two guide rails that rest the eye between fixes"
                                )
                                SharedTooltipIconButton(
                                    text = linesText,
                                    description = linesDescription,
                                    onClick = onPerceptionLines,
                                    active = perceptionLinesVisible,
                                    modifier = Modifier.testTag("EpubTopPerceptionLines")
                                        .semantics { contentDescription = linesText }
                                ) {
                                    // Tinted like the slider tool: a reader who turned the rails on
                                    // needs to see at a glance that they are on.
                                    Icon(
                                        SharedReaderIcons.PerceptionLines,
                                        contentDescription = null,
                                        tint = if (perceptionLinesVisible) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            inactiveTint
                                        }
                                    )
                                }
                            }
                            ReaderTool.DICTIONARY -> SharedTooltipIconButton(
                                text = dictionaryText,
                                description = dictionaryDescription,
                                onClick = onOpenDictionarySettings,
                                modifier = Modifier.testTag("EpubTopDictionary")
                                    .semantics { contentDescription = dictionaryContentDescription }
                            ) {
                                Icon(SharedReaderIcons.ExternalApps, contentDescription = null, tint = inactiveTint)
                            }
                            ReaderTool.AI_FEATURES -> if (aiAvailable) {
                                SharedTooltipIconButton(
                                    text = aiText,
                                    description = aiDescription,
                                    onClick = onOpenAiHub,
                                    modifier = Modifier.testTag("EpubTopAi")
                                        .semantics { contentDescription = aiContentDescription }
                                ) {
                                    Icon(SharedReaderIcons.Ai, contentDescription = null, tint = inactiveTint)
                                }
                            }
                            else -> Unit
                        }
                    }
                    if (hasMediaOverlayNarration) {
                        // The icon's description is the *action*, following the read-aloud button
                        // above: a screen reader has to say what pressing this does, and one name
                        // for both states leaves the button reading identically whether narration is
                        // running or not. The tooltip keeps the feature name as its label.
                        val narrationActionDescription = readerString(
                            if (isMediaOverlayActive) "content_desc_media_overlay_stop" else "content_desc_media_overlay_start",
                            if (isMediaOverlayActive) "Stop narration" else "Start narration"
                        )
                        SharedTooltipIconButton(
                            text = readerString("media_overlay_title", "Narration"),
                            description = narrationActionDescription,
                            onClick = onToggleMediaOverlay,
                            modifier = Modifier
                                .testTag(SharedMobileEpubAxTags.MEDIA_OVERLAY)
                                .semantics { contentDescription = narrationActionDescription }
                        ) {
                            Icon(
                                // Auto-mirrored like the drawable it replaces: the speaker has to face
                                // the sound in an RTL layout.
                                SharedReaderIcons.VolumeUp,
                                contentDescription = null,
                                tint = if (isMediaOverlayActive) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                    Box {
                        SharedTooltipIconButton(
                            text = moreText,
                            description = moreDescription,
                            onClick = { onShowMoreChange(true) },
                            modifier = Modifier.testTag(SharedMobileEpubAxTags.MORE)
                                .semantics { contentDescription = moreContentDescription }
                        ) {
                            Icon(Icons.Default.MoreVert, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
                        }
                        // Tools open as a sheet rather than a dropdown anchored under a 56dp bar: see
                        // `SharedReaderOverflowSheet` for why. Every row below is still rendered by the
                        // shared section renderer, so the menu's structure, gating and order can only
                        // change in one place (see SharedReaderEpubOverflowSections.kt).
                        SharedReaderOverflowSheet(
                            visible = showMore,
                            onDismiss = { onShowMoreChange(false) },
                            title = moreText,
                        ) {
                            SharedReaderOverflowSectionList(overflowSections) { section ->
                                SharedReaderEpubOverflowSection(
                                    section = section,
                                    menuState = menuState,
                                    state = overflowState,
                                    labels = overflowLabels,
                                    callbacks = overflowCallbacks,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (tabStrip != null) {
            // Same surface and hairline as the toolbar so the two read as one chrome block; the
            // strip itself paints no fill in this mode.
            SharedReaderToolbarSurface(edge = SharedReaderBarEdge.TOP) { tabStrip() }
        }
    }
}

/** The tools both bars can host - Android benchmark `epubToolbarTools`, one definition for both
 * hosts now that Android's own bar is an adapter. */
val SharedMobileEpubToolbarTools = setOf(
    ReaderTool.THEME,
    ReaderTool.SLIDER,
    ReaderTool.TOC,
    ReaderTool.FORMAT,
    ReaderTool.SEARCH,
    ReaderTool.TTS_CONTROLS,
    ReaderTool.BRIGHTNESS,
    ReaderTool.SCREEN_ORIENTATION,
    ReaderTool.PERCEPTION_LINES,
    ReaderTool.DICTIONARY,
    ReaderTool.AI_FEATURES
)

internal val SharedMobileEpubCustomizableTools = SharedMobileEpubToolbarTools + setOf(
    ReaderTool.READING_MODE,
    ReaderTool.BOOKMARK,
    ReaderTool.TAP_TO_TURN,
    ReaderTool.PAGE_TURN_ANIM,
    ReaderTool.KEEP_SCREEN_ON,
    ReaderTool.VISUAL_OPTIONS,
    ReaderTool.AUTO_SCROLL,
    ReaderTool.TTS_SETTINGS,
    ReaderTool.TTS_REPLACEMENTS,
    ReaderTool.BOOK_REPLACEMENTS,
    ReaderTool.FILE_INFO,
    ReaderTool.AI_FEATURES
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharedMobileEpubToolbarCustomizationSheet(
    toolbarPreferences: ReaderToolbarPreferences,
    onToolbarPreferencesChange: (ReaderToolbarPreferences) -> Unit,
    onDismiss: () -> Unit,
) {
    var localHiddenTools by remember { mutableStateOf(toolbarPreferences.hiddenToolIds) }
    var flatItems by remember {
        mutableStateOf(
            buildSharedEpubToolbarItems(
                preferences = toolbarPreferences,
                toolbarTools = SharedMobileEpubToolbarTools,
                availableTools = SharedMobileEpubCustomizableTools,
            )
        )
    }

    val lazyListState = rememberLazyListState()
    val dragDropState = rememberSharedToolbarDragDropState(
        lazyListState = lazyListState,
        flatItems = { flatItems },
        onFlatItemsChange = { flatItems = it },
    )

    val commitDragDrop = {
        val next = buildSharedEpubToolbarCommit(flatItems, localHiddenTools, SharedMobileEpubToolbarTools)
        localHiddenTools = next.hiddenToolIds
        onToolbarPreferencesChange(next)
    }

    val resetToDefault = {
        val defaults = ReaderToolbarPreferences()
        localHiddenTools = defaults.hiddenToolIds
        flatItems = buildSharedEpubToolbarItems(
            preferences = defaults,
            toolbarTools = SharedMobileEpubToolbarTools,
            availableTools = SharedMobileEpubCustomizableTools,
        )
        onToolbarPreferencesChange(defaults.sanitized())
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 720.dp),
        ) {
            SharedToolbarCustomizationHeader(
                title = readerString("title_customize_toolbar", "Customize Toolbar"),
                onReset = resetToDefault,
                onDismiss = onDismiss,
            )
            SharedToolbarDragDropList(
                flatItems = flatItems,
                dragDropState = dragDropState,
                emptyPlaceholderTitle = "Drop tools here",
                moreMenuTitle = "More Menu",
                toolRow = { item, isDragging ->
                    val tool = item.toolId?.let(ReaderTool::fromId)
                    if (tool != null) {
                        SharedToolbarDragRow(
                            title = tool.title,
                            isDragging = isDragging,
                            leadingIcon = { SharedEpubToolbarDragIcon(tool) },
                            onDragStart = { dragDropState.onDragStart(item.id) },
                            onDrag = { dragDropState.onDrag(it) },
                            onDragEnd = {
                                dragDropState.onDragEnd()
                                flatItems = sanitizeSharedToolbarPlaceholders(flatItems)
                                commitDragDrop()
                            },
                        )
                    }
                },
                moreToolRow = { item ->
                    val tool = item.toolId?.let(ReaderTool::fromId)
                    if (tool != null) {
                        SharedToolbarMoreVisibilityRow(
                            title = tool.title,
                            visible = !localHiddenTools.contains(tool.id),
                            onToggle = {
                                val next = if (localHiddenTools.contains(tool.id)) {
                                    localHiddenTools - tool.id
                                } else {
                                    localHiddenTools + tool.id
                                }
                                localHiddenTools = next
                                onToolbarPreferencesChange(
                                    toolbarPreferences.copy(hiddenToolIds = next).sanitized()
                                )
                            },
                        )
                    }
                },
            )
        }
    }
}

/**
 * The EPUB reader's bottom chrome - Android's benchmark bar, and now the only implementation.
 *
 * Same contract as [SharedMobileEpubTopBar]: the host owns visibility, this owns the tool row, its
 * order (the host passes [tools], already filtered by `sharedEpubToolbarTools`), the Android
 * tooltips/accessibility labels and the read-aloud entry's state. [bottomInset] paints the
 * system-bar inset *inside* the Surface so the tonal background reaches the screen edge; the host
 * only has to hand over the platform's navigation-bar height (or `safeDrawing`'s bottom inset).
 */
@Composable
fun SharedMobileEpubBottomBar(
    tools: List<ReaderTool>,
    isBookmarked: Boolean,
    onToc: () -> Unit,
    onFormat: () -> Unit,
    onSearch: () -> Unit,
    onTheme: () -> Unit,
    onBookmark: () -> Unit,
    onVisualOptions: () -> Unit,
    onOpenSlider: () -> Unit,
    onDictionary: () -> Unit,
    onBrightness: () -> Unit = {},
    onScreenOrientation: () -> Unit = {},
    onPerceptionLines: () -> Unit = {},
    perceptionLinesVisible: Boolean = false,
    onOpenAiHub: () -> Unit = {},
    aiAvailable: Boolean = false,
    localTtsState: SharedMobileEpubLocalTtsState,
    onLocalTtsToggle: () -> Unit,
    onLocalTtsStop: () -> Unit = {},
    cloudTtsState: ReaderCloudTtsState = ReaderCloudTtsState(),
    cloudTtsAvailable: Boolean = false,
    onCloudTtsToggle: () -> Unit = {},
    onCloudTtsStop: () -> Unit = {},
    /** Same rule as the top bar: muted, labelled, and inert while a listen session holds the audio. */
    readAloudAvailability: SharedReaderTtsAvailability = SharedReaderTtsAvailability.AVAILABLE,
    /** System-bar space the bar must paint below its 45.dp tool row; 0.dp when bars are hidden. */
    bottomInset: Dp = 0.dp,
    /** Android benchmark: the slider tool turns primary while the page slider is up. */
    isSliderActive: Boolean = false,
    modifier: Modifier = Modifier
) {
    // Android benchmark (`EpubReaderControls`): the same tooltip/accessibility pairs as the top bar.
    // `Modifier.semantics { }` is not a composable scope, so the labels are resolved up front.
    val themeText = readerString("tooltip_theme", "Theme")
    val themeDescription = readerString("tooltip_theme_desc", "Theme Settings")
    // Android benchmark: the theme button's *description* is its accessibility label.
    val themeContentDescription = readerString("tooltip_theme_desc", "Theme Settings")
    val tocText = readerString("tooltip_toc", "Table of Contents")
    val tocDescription = readerString("tooltip_toc_desc", "Browse chapters and navigate to any section")
    val tocContentDescription = readerString("content_desc_chapters_menu", "Chapters Menu")
    val formatText = readerString("tooltip_format", "Text Format")
    val formatDescription = readerString(
        "tooltip_format_desc",
        "Adjust font, size, line height, alignment, and custom fonts"
    )
    val formatContentDescription = readerString("content_desc_text_formatting", "Text Formatting")
    val searchText = readerString("tooltip_search", "Search")
    val searchDescription = readerString("tooltip_search_desc", "Find any word or phrase in this book")
    val sliderText = readerString("tooltip_slider", "Page Slider")
    val sliderDescription = readerString(
        "tooltip_slider_desc",
        "Drag to jump quickly to any page in the document"
    )
    val sliderContentDescription = readerString("content_desc_navigate_slider", "Navigate with slider")
    val brightnessText = readerString("reader_brightness_title", "Brightness")
    val brightnessDescription = readerString("reader_brightness_system_desc", "Follows the device brightness setting.")
    val orientationText = readerString("menu_screen_orientation", "Screen Orientation")
    val orientationDescription = readerString(
        "visual_options_screen_orientation_desc",
        "Choose whether the reader follows the system orientation or prefers portrait or landscape when Android allows it."
    )
    val dictionaryText = readerString("tooltip_dictionary", "Dictionary")
    val dictionaryDescription = readerString("tooltip_dictionary_desc", "Choose your preferred app for word lookups")
    val dictionaryContentDescription = readerString("content_desc_dictionary_settings", "Dictionary Settings")
    val aiText = readerString("tooltip_ai", "AI Features")
    val aiDescription = readerString("tooltip_ai_desc", "Summarize the current chapter or page using AI")
    val aiContentDescription = readerString("ai_features_title", "AI Features")
    val visualOptionsText = readerString("menu_visual_options", "Visual Options")
    val bookmarkText = if (isBookmarked) {
        readerString("menu_remove_bookmark", "Remove bookmark")
    } else {
        readerString("menu_bookmark_this_page", "Bookmark this page")
    }
    val onReadAloudToggle = if (cloudTtsAvailable) onCloudTtsToggle else onLocalTtsToggle
    val onReadAloudStop = if (cloudTtsAvailable) onCloudTtsStop else onLocalTtsStop
    // Android benchmark (EpubReaderControls.kt:359-369): chrome TTS tap stops
    // the active session and shows a stop-X; pause/resume lives in the overlay.
    val readAloud = sharedReadAloudChromeState(
        localTtsState = localTtsState,
        cloudTtsState = cloudTtsState,
        cloudTtsAvailable = cloudTtsAvailable,
        availability = readAloudAvailability,
    )
    SharedReaderToolbarSurface(
        height = SharedReaderEpubBottomBarHeight + bottomInset,
        edge = SharedReaderBarEdge.BOTTOM,
        modifier = modifier.testTag(SharedMobileEpubAxTags.BOTTOM_BAR)
    ) {
        Column(Modifier.fillMaxWidth()) {
            SharedEpubBottomToolbarRow {
                tools.forEach { tool ->
                    val inactiveTint = MaterialTheme.colorScheme.onSurface
                    when (tool) {
                        ReaderTool.TOC -> SharedTooltipIconButton(
                            text = tocText,
                            description = tocDescription,
                            onClick = onToc,
                            modifier = Modifier.testTag("EpubBottomToc")
                                .semantics { contentDescription = tocContentDescription }
                        ) {
                            Icon(SharedReaderIcons.Chapters, contentDescription = null, tint = inactiveTint)
                        }
                        ReaderTool.FORMAT -> SharedTooltipIconButton(
                            text = formatText,
                            description = formatDescription,
                            onClick = onFormat,
                            modifier = Modifier.testTag("EpubBottomFormat")
                                .semantics { contentDescription = formatContentDescription }
                        ) {
                            Icon(SharedReaderIcons.FormatSize, contentDescription = null, tint = inactiveTint)
                        }
                        ReaderTool.SEARCH -> SharedTooltipIconButton(
                            text = searchText,
                            description = searchDescription,
                            onClick = onSearch,
                            modifier = Modifier.testTag("EpubBottomSearch")
                                .semantics { contentDescription = searchText }
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null, tint = inactiveTint)
                        }
                        ReaderTool.THEME -> SharedTooltipIconButton(
                            text = themeText,
                            description = themeDescription,
                            onClick = onTheme,
                            modifier = Modifier.testTag("EpubBottomTheme")
                                .semantics { contentDescription = themeContentDescription }
                        ) {
                            Icon(SharedReaderIcons.Palette, contentDescription = null, tint = inactiveTint)
                        }
                        ReaderTool.BOOKMARK -> SharedTooltipIconButton(
                            text = bookmarkText,
                            onClick = onBookmark,
                            active = isBookmarked,
                            modifier = Modifier.testTag("EpubBottomBookmark")
                                .semantics { contentDescription = bookmarkText }
                        ) {
                            Icon(
                                if (isBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                contentDescription = null,
                                tint = if (isBookmarked) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    inactiveTint
                                }
                            )
                        }
                        ReaderTool.VISUAL_OPTIONS -> SharedTooltipIconButton(
                            text = visualOptionsText,
                            onClick = onVisualOptions,
                            modifier = Modifier.testTag("EpubBottomVisual")
                                .semantics { contentDescription = visualOptionsText }
                        ) {
                            Icon(Icons.Default.Visibility, contentDescription = null, tint = inactiveTint)
                        }
                        ReaderTool.SLIDER -> SharedTooltipIconButton(
                            text = sliderText,
                            description = sliderDescription,
                            onClick = onOpenSlider,
                            active = isSliderActive,
                            modifier = Modifier.testTag("EpubBottomSlider")
                                .semantics { contentDescription = sliderContentDescription }
                        ) {
                            Icon(
                                SharedReaderIcons.Slider,
                                contentDescription = null,
                                tint = if (isSliderActive) MaterialTheme.colorScheme.primary else inactiveTint
                            )
                        }
                        ReaderTool.DICTIONARY -> SharedTooltipIconButton(
                            text = dictionaryText,
                            description = dictionaryDescription,
                            onClick = onDictionary,
                            modifier = Modifier.testTag("EpubBottomDictionary")
                                .semantics { contentDescription = dictionaryContentDescription }
                        ) {
                            Icon(SharedReaderIcons.ExternalApps, contentDescription = null, tint = inactiveTint)
                        }
                        ReaderTool.BRIGHTNESS -> SharedTooltipIconButton(
                            text = brightnessText,
                            description = brightnessDescription,
                            onClick = onBrightness,
                            modifier = Modifier.testTag("EpubBottomBrightness")
                                .semantics { contentDescription = brightnessText }
                        ) {
                            Icon(SharedReaderIcons.Contrast, contentDescription = null, tint = inactiveTint)
                        }
                        ReaderTool.SCREEN_ORIENTATION -> SharedTooltipIconButton(
                            text = orientationText,
                            description = orientationDescription,
                            onClick = onScreenOrientation,
                            modifier = Modifier.testTag("EpubBottomOrientation")
                                .semantics { contentDescription = orientationText }
                        ) {
                            Icon(Icons.Default.ScreenRotation, contentDescription = null, tint = inactiveTint)
                        }
                        ReaderTool.PERCEPTION_LINES -> {
                            val linesText = readerString("menu_perception_lines", "Perception Lines")
                            val linesDescription = readerString(
                                "menu_perception_lines_desc",
                                "Two guide rails that rest the eye between fixes"
                            )
                            SharedTooltipIconButton(
                                text = linesText,
                                description = linesDescription,
                                onClick = onPerceptionLines,
                                active = perceptionLinesVisible,
                                modifier = Modifier.testTag("EpubBottomPerceptionLines")
                                    .semantics { contentDescription = linesText }
                            ) {
                                Icon(
                                    SharedReaderIcons.PerceptionLines,
                                    contentDescription = null,
                                    tint = if (perceptionLinesVisible) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        inactiveTint
                                    }
                                )
                            }
                        }
                        ReaderTool.AI_FEATURES -> if (aiAvailable) {
                            SharedTooltipIconButton(
                                text = aiText,
                                description = aiDescription,
                                onClick = onOpenAiHub,
                                modifier = Modifier.testTag("EpubBottomAi")
                                    .semantics { contentDescription = aiContentDescription }
                            ) {
                                Icon(SharedReaderIcons.Ai, contentDescription = null, tint = inactiveTint)
                            }
                        }
                        ReaderTool.TTS_CONTROLS -> SharedTooltipIconButton(
                            text = readAloud.text,
                            description = readAloud.description,
                            onClick = {
                                when {
                                    readAloud.blocked -> Unit
                                    readAloud.active -> onReadAloudStop()
                                    else -> onReadAloudToggle()
                                }
                            },
                            active = readAloud.active,
                            modifier = Modifier.testTag("EpubBottomTts")
                                .semantics { contentDescription = readAloud.contentDescription }
                        ) {
                            Icon(
                                readAloud.icon,
                                contentDescription = null,
                                tint = readAloud.tint(inactiveTint)
                            )
                        }
                        else -> Unit
                    }
                }
            }
            if (bottomInset > 0.dp) {
                Spacer(Modifier.height(bottomInset))
            }
        }
    }
}

@Composable
internal fun SharedMobileEpubBookReplacementControls(
    preferences: ReaderBookReplacementPreferences,
    bookId: String,
    onPreferencesChange: (ReaderBookReplacementPreferences) -> Unit,
    modifier: Modifier = Modifier
) {
    val rules = preferences.rulesForFile(bookId)
    var editingRuleId by remember(bookId) { mutableStateOf<String?>(null) }
    var isAdding by remember(bookId) { mutableStateOf(false) }
    val editingRule = editingRuleId?.let { id -> rules.firstOrNull { it.id == id } }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            readerString("menu_book_word_replacements", "Book Word Replacements"),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "Replace visible text in this book only. Locations, bookmarks, and the original EPUB remain unchanged.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(onClick = { isAdding = true; editingRuleId = null }) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(readerString("book_replacements_add_rule", "Add rule"))
        }
        if (isAdding || editingRule != null) {
            SharedMobileEpubBookReplacementEditor(
                seed = editingRule,
                newRuleId = "book_${currentTimestamp()}_${rules.size}",
                onCancel = { isAdding = false; editingRuleId = null },
                onSave = { saved ->
                    val updated = if (editingRule == null) rules + saved else rules.map { if (it.id == editingRule.id) saved else it }
                    onPreferencesChange(preferences.withFileRules(bookId, updated))
                    isAdding = false
                    editingRuleId = null
                }
            )
        }
        if (rules.isEmpty()) {
                Text(
                    readerString("tts_replacements_empty", "No replacements for this book yet."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
        } else {
            rules.forEach { rule ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${rule.from} → ${
                                    rule.to.ifBlank {
                                        readerString("tts_replacements_remove_marker", "(remove)")
                                    }
                                }",
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                buildList {
                                    add(if (rule.isRegex) "Regex" else "Plain text")
                                    if (rule.wholeWord) add("whole word")
                                    if (rule.matchCase) add("case-sensitive")
                                }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = rule.enabled,
                            onCheckedChange = { enabled ->
                                onPreferencesChange(
                                    preferences.withFileRules(bookId, rules.map { if (it.id == rule.id) it.copy(enabled = enabled) else it })
                                )
                            }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { editingRuleId = rule.id; isAdding = false }) {
                Text(readerString("action_edit", "Edit"))
            }
                        TextButton(onClick = {
                            onPreferencesChange(preferences.withFileRules(bookId, rules.filterNot { it.id == rule.id }))
                        }) { Text(readerString("action_delete", "Delete")) }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
internal fun SharedMobileEpubBookReplacementEditor(
    seed: ReaderWordReplacementRule?,
    newRuleId: String,
    onCancel: () -> Unit,
    onSave: (ReaderWordReplacementRule) -> Unit
) {
    val ruleId = seed?.id ?: newRuleId
    var from by remember(ruleId) { mutableStateOf(seed?.from.orEmpty()) }
    var to by remember(ruleId) { mutableStateOf(seed?.to.orEmpty()) }
    var enabled by remember(ruleId) { mutableStateOf(seed?.enabled ?: true) }
    var isRegex by remember(ruleId) { mutableStateOf(seed?.isRegex ?: false) }
    var wholeWord by remember(ruleId) { mutableStateOf(seed?.wholeWord ?: true) }
    var matchCase by remember(ruleId) { mutableStateOf(seed?.matchCase ?: false) }
    val draft = ReaderWordReplacementRule(ruleId, from, to, enabled, isRegex, matchCase, wholeWord)
    val validation = ReaderWordReplacementEngine.validate(draft)

    Surface(shape = RoundedCornerShape(12.dp), tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (seed == null) "New replacement" else "Edit replacement", fontWeight = FontWeight.SemiBold)
            OutlinedTextField(from, { from = it }, label = { Text(readerString("tts_replacements_label_replace", "Replace")) }, isError = !validation.isValid, modifier = Modifier.fillMaxWidth())
            validation.message?.takeIf { !validation.isValid }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            OutlinedTextField(to, { to = it }, label = { Text(readerString("book_replacements_label_with", "With")) }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(enabled, { enabled = !enabled }, label = { Text(readerString("tts_replacements_chip_enabled", "Enabled")) })
                FilterChip(isRegex, { isRegex = !isRegex }, label = { Text(readerString("tts_replacements_chip_regex", "Regex")) })
                FilterChip(wholeWord, { wholeWord = !wholeWord }, label = { Text(readerString("tts_replacements_chip_whole_word", "Whole word")) })
                FilterChip(matchCase, { matchCase = !matchCase }, label = { Text(readerString("tts_replacements_chip_match_case", "Match case")) })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onCancel) { Text(readerString("action_cancel", "Cancel")) }
            TextButton(enabled = validation.isValid, onClick = { onSave(draft) }) {
                Text(readerString("action_save", "Save"))
            }
            }
        }
    }
}

/**
 * The read-aloud entry's label, glyph and state, resolved once for both chrome bars.
 *
 * @property blocked true when a listen session owns the audio. The control stays visible with its
 *   explanation in [text] and [description]; [tint] keeps it visibly inert until the session ends.
 */
private class SharedReadAloudChromeState(
    val active: Boolean,
    val blocked: Boolean,
    val icon: ImageVector,
    val text: String,
    val description: String,
    val contentDescription: String,
) {
    @Composable
    fun tint(inactive: Color): Color = when {
        active -> MaterialTheme.colorScheme.primary
        blocked -> inactive.copy(alpha = 0.38f)
        else -> inactive
    }
}

@Composable
private fun sharedReadAloudChromeState(
    localTtsState: SharedMobileEpubLocalTtsState,
    cloudTtsState: ReaderCloudTtsState,
    cloudTtsAvailable: Boolean,
    availability: SharedReaderTtsAvailability,
): SharedReadAloudChromeState {
    val active = if (cloudTtsAvailable) {
        cloudTtsState.isLoading || cloudTtsState.isPlaying || cloudTtsState.isPaused
    } else {
        localTtsState != SharedMobileEpubLocalTtsState.IDLE
    }
    val blocked = !active && availability == SharedReaderTtsAvailability.BLOCKED_BY_LISTEN
    val icon = when {
        active -> SharedReaderIcons.Close
        cloudTtsAvailable -> cloudTtsState.icon()
        else -> localTtsState.icon()
    }
    val text = when {
        active -> readerString("tooltip_tts_stop", "Stop Text-to-Speech")
        blocked -> readerString("read_aloud_unavailable_listening", "Read aloud unavailable while listening")
        else -> readerString("tooltip_tts_start", "Start Text-to-Speech")
    }
    val description = when {
        active -> readerString("tooltip_tts_stop_desc", "Stop the current read-aloud session")
        blocked -> readerString(
            "read_aloud_unavailable_listening_desc",
            "Stop the audiobook to read this book aloud"
        )
        else -> readerString("tooltip_tts_start_desc", "Read the book aloud using your device's voice engine")
    }
    val contentDescription = when {
        active -> readerString("content_desc_stop_tts", "Stop TTS")
        blocked -> readerString(
            "content_desc_read_aloud_blocked",
            "Read aloud unavailable while listening"
        )
        else -> readerString("content_desc_start_tts", "Start TTS")
    }
    return SharedReadAloudChromeState(
        active = active,
        blocked = blocked,
        icon = icon,
        text = text,
        description = description,
        contentDescription = contentDescription,
    )
}

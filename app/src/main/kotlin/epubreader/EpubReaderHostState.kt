package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.BuildConfig
import io.github.fpqc.doxa.ReaderBrightnessSettings
import io.github.fpqc.doxa.loadReaderBrightnessSettings
import io.github.fpqc.doxa.saveReaderBrightnessSettings
import io.github.fpqc.doxa.isByokCloudTtsAvailable
import io.github.fpqc.doxa.loadEpubRightToLeftPagination
import io.github.fpqc.doxa.saveEpubRightToLeftPagination
import io.github.fpqc.doxa.ReaderScreenOrientationMode
import io.github.fpqc.doxa.saveReaderScreenOrientationMode
import io.github.fpqc.doxa.loadReaderScreenOrientationMode
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.tts.TtsPlaybackManager
import io.github.fpqc.doxa.tts.loadTtsMode

/**
 * Typed holder for dictionary/AI lookup and toolbar-customization preferences.
 * Extracted from [EpubReaderHost] for ART verifier-size reasons; behavior matches
 * the original inline `remember { mutableStateOf(load...) }` blocks.
 */
internal class EpubReaderDictionaryToolsState(context: Context) {
    var showDictionarySettingsSheet by mutableStateOf(false)

    var useOnlineDictionary by mutableStateOf(loadUseOnlineDict(context))
    var selectedDictPackage by mutableStateOf(loadExternalDictPackage(context))
    var selectedTranslatePackage by mutableStateOf(loadExternalTranslatePackage(context))
    var selectedSearchPackage by mutableStateOf(loadExternalSearchPackage(context))

    var showCustomizeToolsSheet by mutableStateOf(false)
}

@Composable
internal fun rememberEpubReaderDictionaryToolsState(
    context: Context,
): EpubReaderDictionaryToolsState = remember { EpubReaderDictionaryToolsState(context) }

/**
 * Typed holder for the EPUB reader's persisted reading preferences (system bars,
 * page info, orientation, pagination direction, pull-to-turn, volume scroll,
 * tap-to-turn, realistic page turns and TTS mode). Extracted from
 * [EpubReaderHost] for ART verifier-size reasons.
 */
internal class EpubReaderReadingPrefsState(private val context: Context) {
    var brightness by mutableStateOf(loadReaderBrightnessSettings(context))
        private set
    var keepScreenOn by mutableStateOf(loadKeepScreenOn(context))
        private set
    var systemUiMode by mutableStateOf(loadSystemUiMode(context))
        private set
    var pageInfoMode by mutableStateOf(loadPageInfoMode(context))
        private set
    var pageInfoPosition by mutableStateOf(loadPageInfoPosition(context))
        private set
    var screenOrientationMode by mutableStateOf(loadReaderScreenOrientationMode(context))
        private set
    var rightToLeftPagination by mutableStateOf(loadEpubRightToLeftPagination(context))
        private set
    var showSpreadSettings by mutableStateOf(false)
    var showScreenOrientationSheet by mutableStateOf(false)
    var hideImages by mutableStateOf(loadHideImages(context))
        private set
    var pageSpreadMode by mutableStateOf(loadPageSpreadMode(context))
        private set
    var showVisualOptionsSheet by mutableStateOf(false)
    var volumeScrollEnabled by mutableStateOf(loadVolumeScrollSetting(context))
        private set
    var tapToNavigateEnabled by mutableStateOf(loadTapToNavigateSetting(context))
        private set
    var isPageTurnAnimationEnabled by mutableStateOf(loadPageTurnAnimationSetting(context))
    var currentTtsMode by mutableStateOf(
        loadTtsMode(context).let {
            if (!BuildConfig.IS_PRO && !isByokCloudTtsAvailable(context)) TtsPlaybackManager.TtsMode.BASE else it
        }
    )
    // Perception lines are a global overlay and never enter a layout signature.
    var perceptionLines by mutableStateOf(loadPerceptionLinesSettings(context))
        private set
    var showPerceptionLinesSheet by mutableStateOf(false)

    fun changeBrightness(settings: ReaderBrightnessSettings) {
        brightness = settings
        saveReaderBrightnessSettings(context, settings)
    }

    fun changeKeepScreenOn(enabled: Boolean) {
        keepScreenOn = enabled
        saveKeepScreenOn(context, enabled)
    }

    fun changePerceptionLines(value: ReaderPerceptionLinesSettings) {
        val sanitized = value.sanitized()
        if (sanitized == perceptionLines) return
        perceptionLines = sanitized
        savePerceptionLinesSettings(context, sanitized)
    }

    fun changeRightToLeft(enabled: Boolean) {
        rightToLeftPagination = enabled
        saveEpubRightToLeftPagination(context, enabled)
    }

    fun changeTapToNavigate(enabled: Boolean) {
        tapToNavigateEnabled = enabled
        saveTapToNavigateSetting(context, enabled)
    }

    fun changeVolumeScroll(enabled: Boolean) {
        volumeScrollEnabled = enabled
        saveVolumeScrollSetting(context, enabled)
    }

    fun changeTurnAnimation(enabled: Boolean) {
        isPageTurnAnimationEnabled = enabled
        savePageTurnAnimationSetting(context, enabled)
    }

    fun changeSystemUiMode(value: SystemUiMode) {
        systemUiMode = value
        saveSystemUiMode(context, value)
    }

    fun changePageInfoMode(value: PageInfoMode) {
        pageInfoMode = value
        savePageInfoMode(context, value)
    }

    fun changePageInfoPosition(value: PageInfoPosition) {
        pageInfoPosition = value
        savePageInfoPosition(context, value)
    }

    fun changeHideImages(value: Boolean) {
        hideImages = value
        saveHideImages(context, value)
    }

    fun changePageSpreadMode(value: ReaderPageSpreadMode) {
        pageSpreadMode = value
        savePageSpreadMode(context, value)
    }

    fun changeScreenOrientationMode(value: ReaderScreenOrientationMode) {
        screenOrientationMode = value
        saveReaderScreenOrientationMode(context, value)
    }
}

@Composable
internal fun rememberEpubReaderReadingPrefsState(
    context: Context,
): EpubReaderReadingPrefsState = remember { EpubReaderReadingPrefsState(context) }

/**
 * Typed holder for the EPUB reader's transient navigation and UI state, including
 * note & footnote flows, jump-history navigation anchors and dialog visibility.
 * Extracted from [EpubReaderHost] for ART verifier-size reasons. Only key-less
 * `remember { mutableStateOf }` states live here, so reset semantics are unchanged.
 */
internal class EpubReaderNavigationState {

    var pendingNoteForNewHighlight by mutableStateOf(false)
    private var noteHighlightId by mutableStateOf<String?>(null)

    // CFIs are chapter-relative and multiple notes can share a range.
    fun requestHighlightNote(highlight: UserHighlight?) {
        pendingNoteForNewHighlight = highlight == null
        noteHighlightId = highlight?.id
    }

    fun noteTarget(highlights: List<UserHighlight>): UserHighlight? {
        val id = noteHighlightId ?: return null
        return highlights.firstOrNull { it.id == id }
    }

    fun dismissHighlightNote() {
        noteHighlightId = null
    }

    var activeFootnoteHtml by mutableStateOf<String?>(null)
    val moves = EpubViewportMoves()
    val isNavigatingByToc get() = moves.navigatingByToc

    private var positionRequest = 0L
    var isNavigatingToPosition by mutableStateOf(false)
        private set

    // A new pager scroll can cancel the previous scroll after this one has started.
    // Keep the anchor and loading indicator until the newest request finishes.
    inline fun navigatingToPosition(paged: Boolean = true, move: () -> Unit) {
        if (!paged) return move()
        val request = ++positionRequest
        isNavigatingToPosition = true
        try {
            move()
        } finally {
            if (positionRequest == request) isNavigatingToPosition = false
        }
    }

    fun clearPositionNavigation() {
        isNavigatingToPosition = false
    }


    var chapterToLoadOnSwitch by mutableStateOf<Int?>(null)
    var paginatedReconfigurationAnchor by mutableStateOf<Locator?>(null)
    var isPaginatedReconfigurationRestoring by mutableStateOf(false)

    var showFormatAdjustmentBars by mutableStateOf(false)
}

@Composable
internal fun rememberEpubReaderNavigationState(): EpubReaderNavigationState = remember { EpubReaderNavigationState() }

/**
 * Typed holder for the native vertical reader's one-shot scroll request channels
 * (page / locator / progress / delta requests with their epoch counters).
 * Extracted from [EpubReaderHost] for ART verifier-size reasons.
 */
internal class EpubReaderVerticalScrollRequests {
    // Native scrolling is one continuous list, including across chapter boundaries.
    var viewportHeight: Int = 0
    fun volumeStep(direction: Int): Int = direction * (viewportHeight / 4)

    var nativeEntry by mutableStateOf<NativeEntry?>(null)
    var nativeVerticalScrollRequest by mutableStateOf<Int?>(null)
    var nativeVerticalLocatorScrollRequest by mutableStateOf<Locator?>(null)
    var nativeVerticalLocatorScrollRequestId by mutableLongStateOf(0L)
    var nativeVerticalLocatorScrollKeepVisible by mutableStateOf(false)
    var nativeVerticalProgressScrollRequest by mutableStateOf<Float?>(null)
    var nativeVerticalProgressScrollRequestId by mutableLongStateOf(0L)
    var nativeVerticalScrollDeltaRequest by mutableStateOf<Float?>(null)
    var nativeVerticalScrollDeltaRequestId by mutableLongStateOf(0L)
    var nativeVerticalScrollDeltaAnimated by mutableStateOf(true)
}

@Composable
internal fun rememberEpubReaderVerticalScrollRequests(): EpubReaderVerticalScrollRequests =
    remember { EpubReaderVerticalScrollRequests() }

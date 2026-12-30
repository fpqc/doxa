package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.shared.ui.LocalPageTurnStyle
import io.github.fpqc.doxa.shared.ui.PageTurnStyle
import io.github.fpqc.doxa.shared.ui.PageTurnStylePreference
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.shared.ui.GlobalRuleWarning
import io.github.fpqc.doxa.shared.ui.LocalGlobalRuleWarning
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.foundation.layout.*
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.RenderMode
import org.junit.Test
import io.github.fpqc.doxa.shared.SharedSettingsDestination
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderControlTest {
    @get:Rule val ui = createComposeRule()

    private val a = Control("fixture.toggle")
    private val b = Control("fixture.command")
    private val layout = ControlLayout(Place.entries.associateWith {
        if (it == Place.SHADE) listOf(a, b) else emptyList()
    }, setOf(a, b))

    @Test fun settingsRendersReaderControlsInsideItsScrollingPage() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val pages = mapOf(
            SharedSettingsDestination.READER_SCREEN to R.string.reader_brightness_system,
            SharedSettingsDestination.SPEED_READ to R.string.rsvp_page_dim,
            SharedSettingsDestination.READER_MODE to R.string.menu_reading_mode_vertical,
            SharedSettingsDestination.GESTURES to R.string.menu_tap_to_turn_pages,
            SharedSettingsDestination.VISUAL_OPTIONS to R.string.visual_options_screen_orientation,
            SharedSettingsDestination.PERCEPTION_LINES to R.string.perception_lines_show,
            SharedSettingsDestination.DICTIONARY_APPS to R.string.dict_translate,
        )
        var page by mutableStateOf(pages.keys.first())
        ui.setContent {
            MaterialTheme {
                CompositionLocalProvider(io.github.fpqc.doxa.shared.ui.LocalSettingsPage provides true) {
                    androidx.compose.foundation.lazy.LazyColumn {
                        item { key(page) {
                            ReaderSettingsPage(page, io.github.fpqc.doxa.RenderMode.PAGINATED, {}, false, false,
                                null, null, ReaderTtsReplacementPreferences(), {}) {}
                        } }
                    }
                }
            }
        }
        for ((destination, label) in pages) {
            ui.runOnIdle { page = destination }
            ui.onNodeWithText(context.getString(label)).assertExists()
            ui.onAllNodes(isDialog()).assertCountEquals(0)
        }
    }

    @Test fun settingsOpensTheRequestedRulesTabWithoutAnEmptyBookProfile() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        var destination by mutableStateOf(SharedSettingsDestination.TEXT_REPLACEMENTS)
        ui.setContent {
            MaterialTheme {
                key(destination) {
                    ReaderSettingsPage(destination, io.github.fpqc.doxa.RenderMode.PAGINATED, {}, false, false,
                        null, null, io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences(), {}) {}
                }
            }
        }
        ui.onNodeWithText(context.getString(R.string.replacement_global)).assertIsDisplayed()
        ui.onNodeWithText(context.getString(R.string.replacement_text)).assertIsSelected()
        ui.runOnIdle { destination = SharedSettingsDestination.GLOBAL_TTS_REPLACEMENTS }
        ui.onNodeWithText(context.getString(R.string.action_read_aloud)).assertIsSelected()
    }

    @Test fun copyFromBookAndShelfBothRequireReviewAndAllowUndo() {
        val source = io.github.fpqc.doxa.data.RecentFileItem("fixture-style-a", null,
            io.github.fpqc.doxa.FileType.EPUB, "From book", 0)
        val target = source.copy(bookId = "fixture-style-b", displayName = "To book")
        val group = io.github.fpqc.doxa.Shelf("series", "Test shelf", io.github.fpqc.doxa.ShelfType.MANUAL,
            listOf(source, target))
        var route by mutableStateOf<CopyRoute?>(null)
        ui.setContent {
            MaterialTheme {
                route?.let { step ->
                    StyleTransfer(step, listOf(group), group.books,
                        if (step == CopyRoute.ChooseSource) null else source.bookId,
                        if (step == CopyRoute.ChooseSource) null else source.displayName,
                        if (step == CopyRoute.ChooseSource) group.id else null) { route = null }
                }
            }
        }
        val prefs = context.getSharedPreferences(SETTINGS_PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val key = LOCAL_FONT_SIZE_PREFIX + target.bookId
        assertFalse(prefs.contains(key))
        for ((step, label) in listOf(CopyRoute.ChooseBook to "To book", CopyRoute.ChooseShelf to "Test shelf",
            CopyRoute.ChooseSource to "From book")) {
            ui.runOnIdle { route = step }
            ui.onNodeWithText(label).performClick()
            ui.onNodeWithText("Review style").assertIsDisplayed()
            ui.runOnIdle { assertFalse(prefs.contains(key)) }
            ui.onNodeWithText(context.getString(R.string.action_apply)).performClick()
            ui.runOnIdle { assertTrue(prefs.contains(key)) }
            ui.onNodeWithText(context.getString(R.string.qs_undo)).performClick()
            ui.runOnIdle { assertFalse(prefs.contains(key)) }
            ui.onNodeWithText(context.getString(R.string.action_done)).performClick()
        }
    }

    @Test fun stylesMarkOnlyTheOverriddenAttribute() {
        val editor = StyleEditor(context, "override-preview-fixture")
        ui.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalStyleEditor provides editor) {
                    Column {
                        OverrideMarker(StyleField.Size)
                        OverrideMarker(StyleField.Gap)
                    }
                }
            }
        }
        val old = editor.overrides[StyleField.Size]
        try {
            ui.runOnIdle { editor.pin(StyleField.Size) }
            ui.onNodeWithText("Font Size · Global override").assertIsDisplayed()
            if (StyleField.Gap !in editor.overrides) ui.onNodeWithText("Paragraph Gap · Global override").assertDoesNotExist()
            ui.onNodeWithText("Clear").performClick()
            ui.onNodeWithText("Font Size · Global override").assertDoesNotExist()
        } finally {
            BookStyles(context).setOverrides(mapOf(StyleField.Size to old))
        }
    }

    @Test fun suggestedLayoutIsADraftUntilDone() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val suggested = ControlLayout.recommended()
        val old = suggested.copy(compactLabels = false)
        var saved: ControlLayout? = null
        ui.setContent {
            MaterialTheme {
                val panel = remember { settingsPanel(old, true, context::getString) }
                ControlEditor("Test", panel, BarSpace(4, 6), {}, { saved = it })
            }
        }
        val restore = ui.onNodeWithContentDescription(context.getString(R.string.qs_restore_layout))
        restore.performClick()
        ui.onNodeWithContentDescription(context.getString(R.string.qs_undo)).performClick()
        ui.runOnIdle { assertNull(saved) }
        restore.performClick()
        val done = context.getString(R.string.action_done)
        ui.onNode(hasText(done) or hasContentDescription(done)).performClick()
        ui.runOnIdle { assertEquals(suggested, saved) }
    }

    @Test fun brightnessAndTimeoutAreReachableTogether() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        ui.setContent {
            MaterialTheme {
                ReaderSettingsPage(SharedSettingsDestination.READER_SCREEN, io.github.fpqc.doxa.RenderMode.PAGINATED,
                    {}, false, false, null, null, ReaderTtsReplacementPreferences(), {}) {}
            }
        }
        ui.onNodeWithText(context.getString(R.string.reader_brightness_system)).assertExists()
        ui.onNodeWithText(context.getString(R.string.menu_keep_screen_on)).performScrollTo().assertIsDisplayed()
    }

    @Test fun formattingPagesExposeLibraryOrBookScope() {
        var page by mutableStateOf(SharedSettingsDestination.CHARACTER)
        var book by mutableStateOf<String?>(null)
        ui.setContent {
            MaterialTheme {
                androidx.compose.foundation.lazy.LazyColumn {
                    item { FormatSettingsPage(page, book, "Test title", emptyList()) {} }
                }
            }
        }
        for (destination in listOf(SharedSettingsDestination.CHARACTER, SharedSettingsDestination.PARAGRAPH,
                SharedSettingsDestination.READING_THEMES)) {
            ui.runOnIdle { page = destination }
            val themes = destination == SharedSettingsDestination.READING_THEMES
            ui.onNodeWithText(if (themes) "Global defaults" else "Global overrides").assertIsDisplayed()
            if (themes) ui.onNodeWithText("Global overrides").assertDoesNotExist()
            ui.onNodeWithText("Test title").assertDoesNotExist()
            ui.runOnIdle { book = "test-format-scope" }
            ui.onNodeWithText("This book’s style", substring = true).assertIsDisplayed()
            ui.onNodeWithText("Test title").assertIsDisplayed()
            ui.runOnIdle { book = null }
        }
    }

    @Test fun visualOptionsGroupLayoutBeforeBarsAndUseDefaultFirstSegments() {
        ui.setContent {
            val context = androidx.compose.ui.platform.LocalContext.current
            val prefs = remember { EpubReaderReadingPrefsState(context).apply { showScreenOrientationSheet = true } }
            MaterialTheme {
                CompositionLocalProvider(LocalPageTurnStyle provides PageTurnStylePreference(PageTurnStyle.PLAY_BOOKS) {}) {
                    EpubDisplaySheets(prefs, true)
                }
            }
        }
        ui.waitForIdle()
        ui.onNodeWithText("Screen Orientation").assertIsDisplayed()
        val sections = listOf("Screen Orientation", "Page Spread", "Page turn style", "Hide Images",
            "Status bar", "Position", "System UI (Status & Navigation Bars)")
        val tops = sections.map { ui.onNodeWithText(it).fetchSemanticsNode().positionInRoot.y }
        assertTrue(tops.zipWithNext().all { (a, b) -> a < b })
        fun left(label: String) = ui.onNodeWithText(label).fetchSemanticsNode().positionInRoot.x
        val off = ui.onAllNodesWithText("Off")
        assertTrue(left("Rolling Curl") < off.onFirst().fetchSemanticsNode().positionInRoot.x)
        assertTrue(off.onFirst().fetchSemanticsNode().positionInRoot.x < left("Classic Curl"))
        ui.onNodeWithText("Navigation Slider").assertDoesNotExist()
    }

    @Test fun verticalReturnMarkerWorksWithoutAPageThumbnail() {
        var selected = -1
        ui.setContent {
            MaterialTheme {
                EpubReaderPageSlider(
                    returnPage = 6, onOverviewBookmark = { selected = it },
                    showBookPageCount = true, onOpenChapters = {}, isVisible = true,
                    totalPages = 100, sliderCurrentPage = 51f, isTwoPageSpread = false,
                    totalBookPageCount = 0, onScrub = {}, onJumpToPage = {}, onScrubFinished = {}
                )
            }
        }
        ui.onNodeWithContentDescription("Return to page 7").assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(6, selected) }
    }

    @Test fun multipleTextSavesApplyOnceAndGlobalConfirmationCanBeRestored() {
        val warning = GlobalRuleWarning()
        var stored = ReaderBookReplacementPreferences()
        val published = mutableListOf<ReaderBookReplacementPreferences>()
        var open by mutableStateOf(true)
        ui.setContent {
            CompositionLocalProvider(LocalGlobalRuleWarning provides warning) {
                MaterialTheme {
                    if (open) ReplacementsDrawer(
                        Place.BOTTOM, "fixture", "Fixture", ReaderBookReplacementPreferences(),
                        ReaderTtsReplacementPreferences(), { stored = it }, { published.add(it) }, {},
                    ) { open = false }
                }
            }
        }
        fun add(from: String) {
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Add rule"))
            ui.onNodeWithText("Add rule").performClick()
            ui.onNodeWithText("Replace").performTextInput(from)
            ui.onNodeWithText("With").performTextInput("Birch")
            ui.onNodeWithText("Save").performScrollTo().performClick()
            ui.waitForIdle()
        }
        ui.onNodeWithText("Text").performClick()
        add("Oak")
        ui.runOnIdle { assertEquals(1, stored.rulesForFile("fixture").size) }
        add("Elm")
        ui.runOnIdle {
            assertEquals(2, stored.rulesForFile("fixture").size)
            assertTrue(published.isEmpty())
        }
        ui.onNode(hasText("Local rules ", substring = true) and hasClickAction()).performClick()
        ui.onNodeWithText("Global rules").performClick()
        add("Pine")
        ui.onNodeWithText("Don't warn me again").performClick()
        ui.onAllNodesWithText("Save").onLast().performClick()
        ui.runOnIdle {
            assertFalse(warning.enabled)
            assertEquals(1, stored.globalRules.size)
            assertTrue(published.isEmpty())
        }
        ui.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        ui.onAllNodes(isToggleable()).onFirst().performClick()
        ui.runOnIdle { assertTrue(warning.enabled) }
        ui.onNodeWithContentDescription("Close").performClick()
        ui.waitForIdle()
        ui.runOnIdle { assertEquals(listOf(stored), published) }
    }

    @Test fun drawerOpensAtEveryEdgeAndClosesFromItsFreeEdge() {
        var edge by mutableStateOf<Place?>(null)
        ui.setContent {
            MaterialTheme {
                edge?.let { place ->
                    FormatDrawer(place, { true }, { _, _ -> }, {}, { edge = null }) { selected ->
                        androidx.compose.material3.Text("Selected " + selected.name)
                    }
                }
            }
        }
        val tag = ui.onNodeWithTag("FormatHandle")
        for (place in listOf(Place.TOP, Place.BOTTOM, Place.SHADE)) {
            ui.runOnIdle { edge = place }
            ui.waitForIdle()
            val handle = tag.fetchSemanticsNode().boundsInRoot
            val panel = ui.onNodeWithTag("FormatDrawer").fetchSemanticsNode().boundsInRoot
            when (place) {
                Place.TOP -> assertTrue(handle.center.y > panel.center.y)
                Place.BOTTOM -> assertTrue(handle.center.y < panel.center.y)
                else -> assertTrue(handle.center.x < panel.center.x)
            }
            if (place == Place.TOP) {
                ui.onNodeWithText("Paragraph").performClick()
            }
            ui.onNodeWithText("Selected Paragraph").assertIsDisplayed()
            tag.performTouchInput {
                val destination = when (place) {
                    Place.TOP -> center.copy(y = center.y - panel.height * .5f)
                    Place.BOTTOM -> center.copy(y = center.y + panel.height * .5f)
                    else -> center.copy(x = center.x + panel.width * .5f)
                }
                swipe(center, destination, 350)
            }
            ui.waitForIdle()
            tag.assertDoesNotExist()
        }
    }

    @Test fun orientationLockHasDistinctShapesAndReportsStateOnBarsAndTiles() {
        val modes = io.github.fpqc.doxa.ReaderScreenOrientationMode.entries
        assertEquals(3, modes.map { it.controlIcon }.distinct().size)
        var mode by mutableStateOf(io.github.fpqc.doxa.ReaderScreenOrientationMode.FOLLOW_SYSTEM)
        var bar by mutableStateOf(true)
        var held = 0
        ui.setContent {
            MaterialTheme {
                val action = ReaderAction(a, "Orientation test", mode.controlIcon, mode.title,
                    checked = mode.isLocked, hold = { held++ }) { mode = mode.toggled(false) }
                if (bar) BarActions(listOf(action))
                else ShadeContent(ControlPanel(layout.copy(wide = emptySet()), mapOf(a to action)),
                    emptyList(), 0.dp, 0, {}, {}, {})
            }
        }
        for (index in 1..2) {
            val button = ui.onNodeWithContentDescription("Orientation test")
            button.assertIsOff().performClick()
            button.assertIsOn()
            assertEquals(Role.Switch, button.fetchSemanticsNode().config[SemanticsProperties.Role])
            button.performTouchInput { longClick() }
            ui.runOnIdle { assertEquals(index, held); assertTrue(mode.isLocked) }
            button.performClick()
            ui.runOnIdle { bar = false }
        }
    }

    @Test fun readAloudHoldDoesNotStartPlaybackInBarsOrShade() {
        var held = 0
        var clicked = 0
        val action = ReaderAction(a, "Voice test", Icons.Default.Info, hold = { held++ }) { clicked++ }
        var bar by mutableStateOf(true)
        ui.setContent {
            MaterialTheme {
                if (bar) BarActions(listOf(action))
                else ShadeContent(ControlPanel(layout.copy(wide = emptySet()), mapOf(a to action)),
                    emptyList(), 0.dp, 0, {}, {}, {})
            }
        }
        for (i in 1..2) {
            val button = ui.onNodeWithContentDescription("Voice test")
            button.performTouchInput { longClick() }
            ui.runOnIdle { assertEquals(i, held); assertEquals(i - 1, clicked) }
            button.performTouchInput { click() }
            ui.runOnIdle { assertEquals(i, clicked); bar = false }
        }
    }

    @Test fun preparationHasNoBarAndPaginationShowsCountedProgress() {
        val progress = io.github.fpqc.doxa.paginatedreader.PaginationProgress(listOf(3, 1))
        var controls by mutableStateOf(true)
        ui.setContent { MaterialTheme { Column { PaginationStatus(progress, showBar = controls) } } }
        val bar = ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        ui.onNodeWithText(context.getString(io.github.fpqc.doxa.R.string.preparing_stream)).assertIsDisplayed()
        bar.assertDoesNotExist()
        ui.runOnIdle { progress.begin() }
        val label = context.getString(io.github.fpqc.doxa.R.string.paginating_stream)
        ui.onNodeWithText("$label (0%)").assertIsDisplayed()
        bar.assertIsDisplayed()
        ui.runOnIdle { progress.finalized(0) }
        assertEquals(.75f, bar.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current, .001f)
        ui.runOnIdle { controls = false }
        bar.assertDoesNotExist()
        ui.onNodeWithText("$label (75%)").assertIsDisplayed()
        ui.runOnIdle { progress.finalized(1) }
        bar.assertDoesNotExist()
        ui.onNodeWithText(context.getString(io.github.fpqc.doxa.R.string.loading_page)).assertIsDisplayed()
    }

    @Test fun searchLabelsWaitUntilPageCountsAreFinal() {
        val hit = io.github.fpqc.doxa.shared.SearchResult(
            4, "River", androidx.compose.ui.text.AnnotatedString("match"), "match", 0, 0
        )
        var wait by mutableStateOf(PageWait.COUNTING)
        ui.setContent { androidx.compose.material3.Text(SearchLocation(hit, null, wait)) }
        val pending = context.getString(io.github.fpqc.doxa.R.string.paginating_stream)
        ui.onNodeWithText(pending).assertIsDisplayed()
        ui.runOnIdle { wait = PageWait.NONE }
        ui.onNodeWithText(pending).assertDoesNotExist()
        ui.runOnIdle { wait = PageWait.RESTORING }
        ui.onNodeWithText(pending).assertIsDisplayed()
    }

    @Test fun compactNamesAreOptionalAndWideValuesStayVisible() {
        val draft = ControlDraft(layout.resize(a))
        val entries = mapOf(
            a to ReaderAction(a, "Small", Icons.Default.Info) { fail() },
            b to ReaderAction(b, "Wide", Icons.Default.Info, value = "Current") { fail() }
        )
        var editing by mutableStateOf(true)
        ui.setContent {
            MaterialTheme {
                val panel = ControlPanel(draft.layout, entries)
                if (editing) EditorContent("Reader", panel, BarSpace(2, 3), draft, {}, { editing = false })
                else ShadeContent(panel, emptyList(), 0.dp, 0, {}, {}, {})
            }
        }
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val toggle = ui.onNodeWithText(context.getString(io.github.fpqc.doxa.R.string.qs_compact_labels))
        val compact = ui.onNodeWithContentDescription("Small")
        val before = compact.fetchSemanticsNode().boundsInRoot
        // The 72 dp icon surface must already have its name below it when the saved switch is off.
        assertTrue(before.height > with(ui.density) { 72.dp.toPx() })
        toggle.assertIsOff().performClick()
        toggle.assertIsOn()
        assertEquals(before, compact.fetchSemanticsNode().boundsInRoot)
        toggle.performClick().assertIsOff()
        assertEquals(before, compact.fetchSemanticsNode().boundsInRoot)
        toggle.performClick().assertIsOn()
        ui.onNodeWithText(context.getString(io.github.fpqc.doxa.R.string.action_done)).performClick()
        val small = ui.onNodeWithContentDescription("Small")
        val labelled = small.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.height
        ui.onNodeWithText("Current").assertIsDisplayed()
        ui.runOnIdle { draft.undo() }
        assertTrue(small.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.height < labelled)
        ui.onNodeWithText("Current").assertIsDisplayed()
    }

    @Test fun previewPacksBeforeReleaseAndCancelRestoresTheGrid() {
        val draft = ControlDraft(layout)
        val entries = listOf(a, b).associateWith { ReaderAction(it, it.id, Icons.Default.Info) { fail() } }
        ui.setContent {
            MaterialTheme {
                EditorContent("Preview", ControlPanel(draft.layout, entries), BarSpace(2, 3), draft, {}, {})
            }
        }
        val first = ui.onNodeWithContentDescription(a.id)
        val second = ui.onNodeWithContentDescription(b.id)
        val start = first.fetchSemanticsNode().boundsInRoot
        val delta = second.fetchSemanticsNode().boundsInRoot.center - start.center
        first.performTouchInput {
            down(center)
            moveTo(center + delta * .2f, 40)
            moveTo(center + delta, 80)
        }
        ui.waitForIdle()
        ui.runOnIdle {
            assertEquals(Placement(Place.SHADE, 1), draft.target)
            assertEquals(layout, draft.layout)
        }
        val preview = ui.onNodeWithTag("Preview-" + b.id, useUnmergedTree = true)
        assertEquals(start.top, preview.fetchSemanticsNode().boundsInRoot.top, 2f)
        first.performTouchInput { cancel() }
        ui.waitForIdle()
        preview.assertDoesNotExist()
        ui.runOnIdle { assertNull(draft.grabbed); assertFalse(draft.canUndo) }
        first.performClick()
        val circle = ui.onNodeWithTag("ResizeCircle", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val overhang = circle.right - start.right
        assertEquals(with(ui.density) { 4.dp.toPx() }, overhang, 1.5f)
        assertEquals(start.height, first.fetchSemanticsNode().boundsInRoot.height, 1f)
    }

    @Test fun floatingTileShrinksOverEitherBarAndExpandsOnReturn() {
        val draft = ControlDraft(layout)
        val panel = ControlPanel(layout, mapOf(
            a to ReaderAction(a, "First", Icons.Default.Info) { fail() },
            b to ReaderAction(b, "Second", Icons.Default.Info) { fail() }
        ))
        ui.setContent { MaterialTheme { EditorContent("Reader", panel, BarSpace(2, 3), draft, {}, {}) } }
        ui.runOnIdle {
            draft.point = draft.bounds.getValue(ControlSlot(Place.SHADE, a)).center
            draft.grabbed = a
        }
        val floating = ui.onNodeWithTag("DraggedControl", useUnmergedTree = true)
        fun width() = floating.fetchSemanticsNode().boundsInRoot.width
        val full = width()
        for (bar in listOf(Place.TOP, Place.BOTTOM)) {
            ui.mainClock.autoAdvance = false
            ui.runOnIdle { draft.target = Placement(bar, 0) }
            ui.mainClock.advanceTimeBy(80)
            val during = width()
            ui.mainClock.autoAdvance = true
            ui.waitForIdle()
            floating.assertWidthIsEqualTo(48.dp).assertHeightIsEqualTo(48.dp)
            assertTrue(during > width() && during < full)
            ui.runOnIdle { draft.target = Placement(Place.SHADE, 0) }
            ui.waitForIdle()
            assertEquals(full, width(), 1f)
        }
        ui.runOnIdle { draft.cancel() }
        floating.assertDoesNotExist()
        assertEquals(layout, draft.layout)
    }

    @Test fun resizeArrowAndDragToTopAndBack() {
        val draft = ControlDraft(layout)
        val entries = mapOf(
            a to ReaderAction(a, "First", Icons.Default.Info) { fail() },
            b to ReaderAction(b, "Second", Icons.Default.Info) { fail() }
        )
        ui.setContent {
            MaterialTheme {
                EditorContent("Preview", ControlPanel(draft.layout, entries), BarSpace(2, 3), draft, {}, {})
            }
        }
        val first = ui.onNodeWithContentDescription("First")
        first.performClick()
        val full = first.fetchSemanticsNode().boundsInRoot.width
        ui.onNodeWithTag("TileResize").performClick()
        ui.waitForIdle()
        assertTrue(first.fetchSemanticsNode().boundsInRoot.width < full)
        ui.onNodeWithTag("TileResize").performClick()
        ui.waitForIdle()
        assertEquals(full, first.fetchSemanticsNode().boundsInRoot.width, 1f)
        fun moveToSlot(slot: ControlSlot, hold: Boolean) {
            val destination = ui.runOnIdle { draft.bounds.getValue(slot).center }
            val delta = destination - first.fetchSemanticsNode().boundsInRoot.center
            first.performTouchInput {
                down(center)
                if (hold) advanceEventTime(800)
                moveTo(center + delta * 0.2f, 80)
                moveTo(center + delta, 120)
                up()
            }
            ui.waitForIdle()
        }
        moveToSlot(ControlSlot(Place.TOP), true)
        ui.runOnIdle { assertEquals(listOf(a), draft.layout[Place.TOP]) }
        moveToSlot(ControlSlot(Place.SHADE, b), false)
        ui.runOnIdle {
            assertTrue(draft.layout[Place.TOP].isEmpty())
            assertEquals(listOf(a, b), draft.layout[Place.SHADE])
        }
    }

    @Test fun dragReordersTheDraftWithoutExecutingTheControl() {
        var saved: ControlLayout? = null
        var pressed = false
        ui.setContent {
            MaterialTheme {
                ControlEditor("Preview", ControlPanel(layout, mapOf(
                    a to ReaderAction(a, "First", Icons.Default.Info) { pressed = true },
                    b to ReaderAction(b, "Second", Icons.Default.Info) { pressed = true }
                )), BarSpace(2, 3), {}, { saved = it })
            }
        }
        val first = ui.onNodeWithContentDescription("First")
        val second = ui.onNodeWithContentDescription("Second")
        val delta = second.fetchSemanticsNode().boundsInRoot.center - first.fetchSemanticsNode().boundsInRoot.center
        first.performTouchInput {
            down(center)
            advanceEventTime(800)
            moveTo(center + delta, 200)
            up()
        }
        ui.waitForIdle()
        assertTrue(second.fetchSemanticsNode().boundsInRoot.top < first.fetchSemanticsNode().boundsInRoot.top)
        assertNull(saved)
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        ui.onNodeWithText(context.getString(io.github.fpqc.doxa.R.string.action_done)).performClick()
        ui.runOnIdle {
            assertEquals(listOf(b, a), saved?.get(Place.SHADE))
            assertFalse(pressed)
        }
    }

    @Test fun moveAndUndoRevealTheSelectedToolInALongList() {
        val keys = List(24) { Control("test.$it") }
        val long = ControlLayout(Place.entries.associateWith {
            if (it == Place.SHADE) keys else emptyList()
        }, keys.toSet())
        val panel = ControlPanel(long, keys.associateWith { ReaderAction(it, it.id, Icons.Default.Info) { fail() } })
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        ui.setContent { MaterialTheme { ControlEditor("Long", panel, BarSpace(2, 3), {}, {}) } }
        val selected = ui.onNodeWithContentDescription(keys.first().id)
        selected.performClick()
        ui.onNodeWithText(context.getString(io.github.fpqc.doxa.R.string.qs_move)).performClick()
        ui.onNodeWithText(context.getString(io.github.fpqc.doxa.R.string.qs_after, keys.last().id))
            .performScrollTo().performClick()
        ui.waitForIdle()
        selected.assertIsDisplayed()
        ui.onNodeWithContentDescription(keys.last().id).assertIsDisplayed()
        ui.onNodeWithContentDescription(context.getString(io.github.fpqc.doxa.R.string.qs_undo)).performClick()
        ui.waitForIdle()
        selected.assertIsDisplayed()
        ui.onNodeWithContentDescription(keys[1].id).assertIsDisplayed()
    }

    @Test fun wideBrightnessAdjustsInPlaceAndCanReturnToSystem() {
        val key = ReaderTool.BRIGHTNESS.control
        val action = ReaderAction(key, "Brightness", key.editorIcon()) { fail() }
        var setting by mutableStateOf(io.github.fpqc.doxa.ReaderBrightnessSettings())
        var commits = 0
        var details = false
        lateinit var host: android.view.View
        ui.setContent {
            host = androidx.compose.ui.platform.LocalView.current
            MaterialTheme {
                ShadeContent(ControlPanel(ControlLayout.recommended(), mapOf(key to action)),
                    emptyList(), 0.dp, 0, {}, {}, {}, brightnessTile = {
                        ShadeBrightness(setting, { setting = it; commits++ }) { details = true }
                    })
            }
        }
        val adjustable = SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.SetProgress)
        val slider = ui.onNode(adjustable)
        // Material expands the slider semantics beyond the visible track into the adjacent button.
        val track = ui.onNodeWithTag("BrightnessTrack")
        val trackBounds = track.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val sliderBounds = slider.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            ui.runOnIdle {
                val expected = android.graphics.Rect()
                android.graphics.RectF(trackBounds.left, trackBounds.top, trackBounds.right, trackBounds.bottom)
                    .round(expected)
                assertEquals(setOf(expected), host.systemGestureExclusionRects.toSet())
            }
        }
        track.performTouchInput { swipeRight() }
        val end = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertTrue("Full swipe $trackBounds ($sliderBounds) ended at $end after $commits saves", end.current >= 85f)
        ui.runOnIdle { assertEquals(1, commits) }
        slider.assertIsDisplayed().performTouchInput {
            swipe(centerLeft + androidx.compose.ui.geometry.Offset(width * .15f, 0f),
                centerRight - androidx.compose.ui.geometry.Offset(width * .15f, 0f), 350)
        }
        val progress = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
        assertTrue("Drag ended at $progress", progress.current in 78f..92f)
        ui.runOnIdle { assertEquals(2, commits) }
        slider.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(62f) }
        ui.runOnIdle { assertEquals(.62f, setting.safeCustomBrightness); assertFalse(setting.useSystemBrightness) }
        slider.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(0f) }
        ui.runOnIdle { assertTrue(setting.useSystemBrightness) }
        ui.onNode(hasContentDescription(context.getString(R.string.reader_brightness_title)) and hasClickAction()
            and !adjustable).performClick()
        ui.runOnIdle { assertTrue(details) }
    }

    @Test fun toggleStaysOpenAndPickerDismisses() {
        var pressed = 0
        var shown by mutableStateOf(true)
        ui.setContent {
            MaterialTheme {
                if (shown) QuickShade(ControlPanel(layout, mapOf(
                    a to ReaderAction(a, "Toggle", Icons.Default.Info, checked = false) { pressed++ },
                    b to ReaderAction(b, "Picker", Icons.Default.Info) { pressed++ },
                )), emptyList(), 0.dp, 0, { shown = false }, {}, {})
            }
        }
        ui.onNodeWithText("Toggle").performClick()
        ui.onNodeWithTag("ReaderQuickShade").assertExists()
        ui.onNodeWithText("Picker").performClick()
        ui.onNodeWithTag("ReaderQuickShade").assertDoesNotExist()
        assertEquals(2, pressed)
    }

    private val context get() = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
    private val controls = List(16) { Control("fixture.$it") }
    private val longLayout = ControlLayout(Place.entries.associateWith {
        if (it == Place.SHADE) controls else emptyList()
    }, controls.drop(1).toSet())
    private val longPanel = ControlPanel(longLayout, controls.associateWith {
        ReaderAction(it, if (it == controls[1]) "Lautst\u00e4rketasten zum Umblättern verwenden" else it.id,
            Icons.Default.Info, value = "Reader value", checked = if (it == controls[0]) true else null) {}
    })

    @Test fun wrongModeToolsConfirmBeforeSwitchingAndRespectSpeech() {
        var paged by mutableStateOf(true)
        var speaking by mutableStateOf(false)
        val changes = mutableListOf<RenderMode>()
        ui.setContent {
            val entries = modeAwareActions(listOf(
                ReaderAction(ReaderTool.AUTO_SCROLL.control, "Scroll", Icons.Default.Info) { fail() },
                ReaderAction(spreadControl, "Spread", Icons.Default.Info, hold = { fail() }) { fail() },
            ), paged, speaking) { changes.add(it) }
            Row { BarActions(entries.values.toList()) }
        }
        val scroll = ui.onNodeWithContentDescription("Scroll")
        val spread = ui.onNodeWithContentDescription("Spread")
        scroll.performClick()
        ui.onNodeWithText(context.getString(R.string.reader_switch_mode_for_auto_scroll)).assertIsDisplayed()
        ui.onNodeWithText(context.getString(R.string.action_cancel)).performClick()
        ui.runOnIdle { assertTrue(changes.isEmpty()) }
        scroll.performClick()
        ui.onNodeWithText(context.getString(R.string.reader_switch_mode_action)).performClick()
        ui.runOnIdle {
            assertEquals(listOf(RenderMode.VERTICAL_SCROLL), changes)
            paged = false
            speaking = true
        }
        spread.assertIsNotEnabled()
        ui.runOnIdle { speaking = false }
        spread.performClick()
        ui.onNodeWithText(context.getString(R.string.reader_switch_mode_for_page_spread)).assertIsDisplayed()
        ui.onNodeWithText(context.getString(R.string.reader_switch_mode_action)).performClick()
        ui.runOnIdle { assertEquals(listOf(RenderMode.VERTICAL_SCROLL, RenderMode.PAGINATED), changes) }
    }

    @Test fun shortWideShadeFitsTheDefaultPagedControlsWithoutScrolling() {
        val defaults = ControlLayout.recommended()
        val panel = settingsPanel(defaults, true, context::getString)
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.requiredSize(720.dp, 340.dp).consumeWindowInsets(WindowInsets.safeDrawing)) {
                    ShadeContent(panel, emptyList(), 0.dp, 0, {}, {}, {}, brightnessTile = {
                        ShadeBrightness(io.github.fpqc.doxa.ReaderBrightnessSettings(), {}, {})
                    })
                }
            }
        }
        val bookmark = ui.onNodeWithContentDescription(panel.entries.getValue(ReaderTool.BOOKMARK.control).label)
        val edit = ui.onNodeWithContentDescription(context.getString(R.string.qs_edit))
        assertTrue(bookmark.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.bottom <=
            edit.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top)
    }

    @Test fun halfWindowAndAccessibleControlsSurviveLargeTextAndRtl() {
        var width by mutableIntStateOf(360)
        var rtl by mutableStateOf(false)
        var edits = 0
        var settings = 0
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, if (rtl) 2f else 1f),
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                MaterialTheme(colorScheme = if (rtl) darkColorScheme() else lightColorScheme()) {
                    Box(Modifier.requiredSize(width.dp, 320.dp).consumeWindowInsets(WindowInsets.safeDrawing)
                        .testTag("window")) {
                        key(width, rtl) {
                            ShadeContent(longPanel, emptyList(), 48.dp, 0, {}, { edits++ }, { settings++ })
                        }
                    }
                }
            }
        }
        val widths = listOf(360, 412, 432, 321, 801)
        for (reverse in listOf(false, true)) for (w in widths) {
            ui.runOnIdle { width = w; rtl = reverse }
            val frame = ui.onNodeWithTag("window").fetchSemanticsNode().boundsInRoot
            val shade = ui.onNodeWithTag("ReaderQuickShade").fetchSemanticsNode().boundsInRoot
            assertEquals(w.toFloat(), frame.width, .1f)
            assertEquals(frame.center.x, shade.left, .51f)
            assertEquals(frame.right, shade.right, .1f)
            ui.onNodeWithContentDescription(controls.first().id).assertIsOn()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Reader value"))
            ui.onNodeWithText(controls.last().id).performScrollTo().assertIsDisplayed()
            ui.onNodeWithContentDescription(context.getString(io.github.fpqc.doxa.R.string.qs_edit))
                .assertIsDisplayed().performClick()
            ui.onNodeWithContentDescription(context.getString(io.github.fpqc.doxa.R.string.qs_settings))
                .assertIsDisplayed().performClick()
        }
        ui.runOnIdle { assertEquals(10, edits); assertEquals(10, settings) }
    }

    @Test fun portraitEditorSeparatesTheLabelSwitchFromTheSelectedPanelAndBottomSlots() {
        val draft = ControlDraft(longLayout).apply { selected = controls.last() }
        var rtl by mutableStateOf(false)
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, if (rtl) 2f else 1f),
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                MaterialTheme {
                    Box(Modifier.requiredSize(321.dp, 680.dp).consumeWindowInsets(WindowInsets.safeDrawing)) {
                        EditorContent("Reader", longPanel.copy(layout = draft.layout), BarSpace(1, 6), draft, {}, {})
                    }
                }
            }
        }
        val bottom = context.getString(R.string.qs_bottom)
        val toggle = ui.onNodeWithText(context.getString(R.string.qs_compact_labels))
        for (reverse in listOf(false, true)) {
            ui.runOnIdle { rtl = reverse }
            ui.onNodeWithContentDescription(controls.last().id).assertIsSelected()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "1 × 2"))
            ui.onNodeWithText(bottom).assertDoesNotExist()
            val slots = ui.onNodeWithContentDescription(bottom).assertIsDisplayed()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.IsTraversalGroup, true))
            ui.onAllNodes(hasContentDescription(context.getString(R.string.qs_add)) and
                hasAnyAncestor(hasContentDescription(bottom))).assertCountEquals(6)
            repeat(2) { state ->
                if (state == 0) toggle.assertIsOff() else toggle.assertIsOn()
                val row = toggle.fetchSemanticsNode().boundsInRoot
                val track = ui.onNodeWithTag("ShadeLabelsSwitch", useUnmergedTree = true)
                    .fetchSemanticsNode().boundsInRoot
                val panelBottom = ui.runOnIdle { draft.bounds.getValue(ControlSlot(Place.SHADE)).bottom }
                val above = track.top - panelBottom
                val below = slots.fetchSemanticsNode().boundsInRoot.top - track.bottom
                assertTrue(row.height >= 48f)
                assertTrue(above >= 8f)
                assertEquals(above, below, 1f)
                assertEquals(reverse, track.center.x < row.center.x)
                toggle.performClick()
            }
        }
    }

    @Test fun shortEditorKeepsBothBarsAndNonDragActionsAccessible() {
        val draft = ControlDraft(longLayout)
        draft.selected = controls.first()
        var saved = false
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 2f),
                LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme {
                    Box(Modifier.requiredSize(321.dp, 340.dp).consumeWindowInsets(WindowInsets.safeDrawing)) {
                        EditorContent("Reader", longPanel.copy(layout = draft.layout), BarSpace(1, 6), draft, {}, { saved = true })
                    }
                }
            }
        }
        ui.onAllNodesWithContentDescription(context.getString(io.github.fpqc.doxa.R.string.qs_add))
            .assertCountEquals(7).apply { onFirst().assertIsDisplayed(); onLast().assertIsDisplayed() }
        ui.onNodeWithTag("TileResize").assertContentDescriptionEquals(context.getString(io.github.fpqc.doxa.R.string.qs_expand))
            .assertIsDisplayed().performClick()
        ui.onNodeWithContentDescription(controls.first().id).assertIsSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "1 × 2"))
        ui.onNodeWithContentDescription(context.getString(io.github.fpqc.doxa.R.string.qs_move)).assertIsDisplayed()
        ui.onNodeWithContentDescription(context.getString(io.github.fpqc.doxa.R.string.action_done)).performClick()
        ui.runOnIdle { assertTrue(saved) }
    }
}

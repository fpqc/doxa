package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.shared.ReaderToolbarPreferences
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class EpubControlLayoutTest {
    private val space = BarSpace(4, 7)
    private val initial = ControlLayout.fromLegacy(ReaderToolbarPreferences(
        hiddenToolIds = setOf("brightness", "bookmark"), bottomToolIds = setOf("toc")
    ))

    @Test fun recommendedLayoutIsCompleteAndCanBePreviewedAndUndone() {
        val suggested = ControlLayout.recommended()
        assertEquals(readerControls.sortedBy { it.id }, suggested.groups.values.flatten().sortedBy { it.id })
        assertTrue(suggested[Place.BOTTOM].isEmpty())
        assertTrue(suggested.compactLabels)
        assertEquals(listOf(ReaderTool.BRIGHTNESS.control, ReaderTool.SCREEN_ORIENTATION.control,
            spreadControl, ReaderTool.READING_MODE.control, ReaderTool.BOOKMARK.control,
            ReaderTool.KEEP_SCREEN_ON.control, ReaderTool.AUTO_SCROLL.control, rsvpControl), suggested[Place.SHADE])
        assertEquals(Place.AVAILABLE, suggested.home(ReaderTool.VISUAL_OPTIONS.control))
        assertEquals(Place.AVAILABLE, suggested.home(ReaderTool.FILE_INFO.control))
        assertTrue(ReaderTool.BRIGHTNESS.control in suggested.wide)
        assertTrue(ReaderTool.VISUAL_OPTIONS.control in suggested.wide)
        assertEquals(listOf(ReaderTool.SEARCH, ReaderTool.FORMAT, ReaderTool.TTS_CONTROLS).map { it.control },
            suggested[Place.TOP])
        val current = suggested.copy(compactLabels = false).resize(ReaderTool.VISUAL_OPTIONS.control)
        val draft = ControlDraft(current)
        draft.restoreLayout()
        assertEquals(suggested, draft.layout)
        draft.undo()
        assertEquals(current, draft.layout)
        val context: android.content.Context = RuntimeEnvironment.getApplication()
        val store = ControlStore(context)
        assertEquals(suggested, ReaderControls(context).layout)
        store.save(current)
        assertEquals(current, ReaderControls(context).layout)
    }

    @Test fun preEditorPlacementsTakePrecedenceOverTheSuggestedLayout() {
        val context: android.content.Context = RuntimeEnvironment.getApplication()
        val order = listOf(ReaderTool.TTS_CONTROLS, ReaderTool.SEARCH, ReaderTool.FORMAT)
        saveToolOrder(context, order)
        val layout = ReaderControls(context).layout
        assertEquals(order.map { it.control }, layout[Place.TOP].take(order.size))
        assertFalse(layout.compactLabels)
    }

    @Test fun legacyGesturesBecomeOneControlAtTheFirstVisiblePlacement() {
        val old = "volume_scroll|tap_to_turn|search||tap_to_turn"
        val migrated = requireNotNull(ControlLayout.decode(old))
        assertEquals(listOf(gesturesControl), migrated[Place.TOP])
        assertTrue(migrated[Place.BOTTOM].isEmpty())
        assertEquals(1, migrated.groups.values.flatten().count { it == gesturesControl })
        assertEquals(migrated, ControlLayout.decode(migrated.encode()))
    }

    @Test fun retiredToolsAreRemovedFromLegacyAndSavedLayouts() {
        val old = ReaderTool.PAGE_TURN_ANIM.control
        assertFalse(old in initial.groups.values.flatten())
        assertFalse(old in initial.wide)
        val saved = initial.copy(groups = initial.groups + (Place.TOP to (initial[Place.TOP] + old + Control("export_annotations") + ReaderTool.TTS_SETTINGS.control + ReaderTool.THEME.control + ReaderTool.SLIDER.control)), wide = initial.wide + old)
        assertEquals(initial, ControlLayout.decode(saved.encode()))
    }

    @Test fun libraryAndReaderSeeTheSameLayoutAndToolCount() {
        val context = RuntimeEnvironment.getApplication()
        val reader = ReaderControls(context)
        val library = ReaderControls(context)
        val stop = reader.observe()
        try {
            val panel = settingsPanel(library.layout, aiAvailable = false, Int::toString)
            assertFalse(ReaderTool.AI_FEATURES.control in panel.entries)
            assertEquals(readerControls.toSet(), settingsPanel(library.layout, true, Int::toString).entries.keys)
            assertEquals(ReaderTool.FORMAT.titleRes.toString(), panel.entries.getValue(ReaderTool.FORMAT.control).label)
            val before = panel.placedCount
            val next = library.layout.move(spreadControl, Place.AVAILABLE, 0, BarSpace(4, 4))
                .copy(compactLabels = true)
            library.save(next)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(next, reader.layout)
            assertEquals(next, ReaderControls(context).layout)
            assertEquals(before - 1, settingsPanel(reader.layout, false, Int::toString).placedCount)
        } finally {
            stop()
        }
    }

    @Test fun visualOptionsStartsLabeledButHonorsSavedCompactChoice() {
        val visual = ReaderTool.VISUAL_OPTIONS.control
        val defaults = ControlLayout.fromLegacy(ReaderToolbarPreferences())
        assertTrue(visual in defaults.wide)
        for (space in listOf(BarSpace(1, 1), BarSpace(8, 8))) {
            assertEquals(visual, defaults.fit(space)[Place.SHADE].first())
        }
        val compact = defaults.resize(visual)
        assertFalse(visual in requireNotNull(ControlLayout.decode(compact.encode())).wide)
    }

    @Test fun previousSpeechShortcutAndBookShortcutMergeIntoOnePlacement() {
        val combined = ReaderTool.BOOK_REPLACEMENTS.control
        val old = ReaderTool.TTS_REPLACEMENTS.id
        val restored = requireNotNull(ControlLayout.decode("$old||${combined.id}||$old"))
        assertEquals(Place.TOP, restored.home(combined))
        assertEquals(1, restored.groups.values.flatten().count { it == combined })
        assertTrue(combined in restored.wide)
        assertFalse(ReaderTool.TTS_REPLACEMENTS.control in readerControls)
    }

    @Test fun labelsAreOptInUndoableAndSavedWithPlacement() {
        val store = ControlStore(RuntimeEnvironment.getApplication())
        val draft = ControlDraft(initial)
        assertFalse(initial.compactLabels)
        draft.showCompactLabels(true)
        assertTrue(draft.changed)
        assertFalse(store.load { ReaderToolbarPreferences() }.compactLabels)
        draft.undo()
        assertEquals(initial, draft.layout)
        draft.showCompactLabels(true)
        store.save(initial.withEdits(draft.layout))
        assertEquals(initial.copy(compactLabels = true), store.load { error("legacy read") })
    }

    @Test fun brightnessSliderKeepsSystemAndTheLastCustomLevelDistinct() {
        val initial = io.github.fpqc.doxa.ReaderBrightnessSettings()
        assertEquals(initial, initial.atPercent(0))
        val dim = initial.atPercent(1)
        assertFalse(dim.useSystemBrightness)
        assertEquals(.01f, dim.safeCustomBrightness)
        val system = dim.atPercent(0)
        assertTrue(system.useSystemBrightness)
        assertEquals(.01f, system.safeCustomBrightness)
        assertEquals(1f, system.atPercent(100).safeCustomBrightness)
    }

    @Test fun modeSpecificActionsKeepTheirSlotsAndOfferOnlyTheOppositeMode() {
        val base = ControlLayout.recommended()
        assertEquals(ReaderPageSpreadMode.AUTO, spreadChoices.first())
        assertEquals(ReaderPageSpreadMode.entries.toSet(), spreadChoices.toSet())
        val auto = ReaderTool.AUTO_SCROLL.control
        val saved = base.move(spreadControl, Place.BOTTOM, 0, space).move(auto, Place.TOP, 0, space)
        for (paged in listOf(true, false)) {
            val live = saved.fit(space)
            assertEquals(auto, live[Place.TOP].first())
            assertEquals(spreadControl, live[Place.BOTTOM].first())
            assertEquals(if (paged) RenderMode.VERTICAL_SCROLL else null, auto.switchTarget(paged))
            assertEquals(if (paged) null else RenderMode.PAGINATED, spreadControl.switchTarget(paged))
            assertEquals(null, rsvpControl.switchTarget(paged))
        }
        val old = requireNotNull(ControlLayout.decode("search||visual_options,brightness|auto_scroll|visual_options"))
        assertEquals(Place.AVAILABLE, old.home(spreadControl))
        assertEquals(listOf(ReaderTool.VISUAL_OPTIONS.control, ReaderTool.BRIGHTNESS.control), old[Place.SHADE])
        assertEquals(Place.AVAILABLE, initial.home(spreadControl))
    }

    @Test fun legacyPreservesBarsAndOverflow() {
        assertEquals(listOf(ReaderTool.TOC.control), initial[Place.BOTTOM])
        assertEquals(Place.TOP, initial.home(ReaderTool.SEARCH.control))
        assertEquals(Place.SHADE, initial.home(ReaderTool.BRIGHTNESS.control))
        assertEquals(Place.AVAILABLE, initial.home(ReaderTool.BOOKMARK.control))
    }

    @Test fun moveRoundTripAndReopen() {
        val c = ReaderTool.BRIGHTNESS.control
        val draft = initial.resize(c).move(c, Place.BOTTOM, 1, space)
        val store = ControlStore(RuntimeEnvironment.getApplication())
        assertEquals(initial, store.load { ReaderToolbarPreferences(setOf("brightness","bookmark"),
            bottomToolIds = setOf("toc")) })
        store.save(draft)
        val saved = ControlStore(RuntimeEnvironment.getApplication()).load { error("legacy read") }
        assertEquals(draft, saved)
        assertTrue(c in saved.move(c, Place.SHADE, 0, space).wide)
    }

    @Test fun fullBarSwapsOnlyWithAnExplicitTarget() {
        val full = BarSpace(3, 1)
        val c = ReaderTool.BRIGHTNESS.control
        assertEquals(initial, initial.move(c, Place.BOTTOM, 1, full))
        val moved = initial.move(c, Place.BOTTOM, 0, full)
        assertEquals(Place.SHADE, moved.home(ReaderTool.TOC.control))
        assertEquals(initial, moved.move(ReaderTool.TOC.control, Place.BOTTOM, 0, full))
    }

    @Test fun resizingAndArbitraryMovesPreserveAllTools() {
        var layout = initial
        for (c in readerControls) for (to in Place.entries) {
            layout = layout.move(c, to, 0, space).resize(c)
            val visible = layout.fit(BarSpace(1, 2))
            assertEquals(readerControls.size, visible.groups.values.flatten().distinct().size)
            assertEquals(readerControls.size, visible.groups.values.flatten().size)
            assertEquals(layout, ControlLayout.decode(layout.encode()))
        }
    }

    @Test fun absentToolsConsumeNoSlotsAndSurviveEdits() {
        val a = Control("a")
        val b = Control("b")
        val c = Control("c")
        val saved = requireNotNull(ControlLayout.decode("a,b||c||a", listOf(a,b,c)))
        val draft = saved.available(setOf(b, c))
        assertEquals(listOf(b), draft.fit(BarSpace(1, 1))[Place.TOP])
        assertEquals(saved, saved.withEdits(draft))
        val updated = saved.withEdits(draft.move(c, Place.TOP, 0, BarSpace(1, 1)))
        assertEquals(listOf(a,c), updated[Place.TOP])
        assertEquals(listOf(b), updated[Place.SHADE])
        assertTrue(a in updated.wide)
    }

    @Test fun narrowWindowIsTemporary() {
        val original = initial.encode()
        assertEquals(0, initial.fit(BarSpace.measured(160, true))[Place.TOP].size)
        assertEquals(original, initial.encode())
        assertEquals(BarSpace(4, 9), BarSpace.measured(448, false))
    }

    @Test fun changingCatalogueKeepsExistingAssignmentsAndAddsNewActionsUnplaced() {
        val custom = Control("reader.custom")
        val ids = readerControls - ReaderTool.BRIGHTNESS.control + custom
        val updated = ControlLayout.decode(initial.encode(), ids)!!
        assertEquals(Place.AVAILABLE, updated.home(custom))
        assertEquals(initial[Place.BOTTOM], updated[Place.BOTTOM])
        assertEquals(ids.toSet(), updated.groups.values.flatten().toSet())
    }
}

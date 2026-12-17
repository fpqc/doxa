package com.aryan.reader.epubreader

import com.aryan.reader.isModBuild
import android.webkit.WebView
import com.aryan.reader.RenderMode
import io.mockk.mockk
import io.mockk.verify
import com.aryan.reader.shared.ReaderToolbarPreferences
import com.aryan.reader.shared.ui.SharedMobileEpubToolbarTools
import com.aryan.reader.shared.ui.SharedToolbarFlatItem
import com.aryan.reader.shared.ui.SharedToolbarFlatItemType
import com.aryan.reader.shared.ui.SharedToolbarSection
import com.aryan.reader.shared.ui.buildSharedEpubToolbarItems
import com.aryan.reader.shared.ui.sanitizeSharedToolbarPlaceholders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EpubReaderBridgeAndControlsTest {

    @Test
    fun `sanitizePlaceholders keeps one header per toolbar section and inserts empty placeholders`() {
        val input = listOf(
            SharedToolbarFlatItem("old_header", SharedToolbarFlatItemType.SECTION_HEADER, section = SharedToolbarSection.BOTTOM),
            SharedToolbarFlatItem("format", SharedToolbarFlatItemType.TOOL, section = SharedToolbarSection.BOTTOM, toolId = ReaderTool.FORMAT.id),
            SharedToolbarFlatItem("more_header", SharedToolbarFlatItemType.MORE_HEADER, title = "More"),
            SharedToolbarFlatItem("reading_mode", SharedToolbarFlatItemType.MORE_TOOL, toolId = ReaderTool.READING_MODE.id)
        )

        val sanitized = sanitizeSharedToolbarPlaceholders(input)

        assertEquals(
            listOf(
                SharedToolbarFlatItemType.SECTION_HEADER,
                SharedToolbarFlatItemType.EMPTY_PLACEHOLDER,
                SharedToolbarFlatItemType.SECTION_HEADER,
                SharedToolbarFlatItemType.TOOL,
                SharedToolbarFlatItemType.SECTION_HEADER,
                SharedToolbarFlatItemType.EMPTY_PLACEHOLDER,
                SharedToolbarFlatItemType.MORE_HEADER,
                SharedToolbarFlatItemType.MORE_TOOL
            ),
            sanitized.map { it.type }
        )
        assertEquals(listOf(SharedToolbarSection.TOP, SharedToolbarSection.BOTTOM, SharedToolbarSection.HIDDEN), sanitized.filter { it.type == SharedToolbarFlatItemType.SECTION_HEADER }.map { it.section })
        assertEquals(ReaderTool.FORMAT.id, sanitized.single { it.type == SharedToolbarFlatItemType.TOOL }.toolId)
    }

    @Test
    fun `updateAutoScrollJs emits start and stop commands`() {
        val webView = mockk<WebView>(relaxed = true)

        updateAutoScrollJs(webView, playing = true, speed = 1.25f)
        updateAutoScrollJs(webView, playing = false, speed = 9f)

        verify { webView.evaluateJavascript("javascript:window.autoScroll.start(1.25);", null) }
        verify { webView.evaluateJavascript("javascript:window.autoScroll.stop();", null) }
    }

    @Test
    fun `web view hit test guard treats chromium null state as unknown tap`() {
        val type = readWebViewHitTestTypeOrNull {
            throw NullPointerException("chromium hit test result missing")
        }

        assertNull(type)
        assertFalse(isWebViewAnchorHitTestType(type))
    }

    @Test
    fun `web view hit test helper detects anchor result types`() {
        assertTrue(isWebViewAnchorHitTestType(WebView.HitTestResult.SRC_ANCHOR_TYPE))
        assertTrue(isWebViewAnchorHitTestType(WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE))
        assertFalse(isWebViewAnchorHitTestType(null))
        assertFalse(isWebViewAnchorHitTestType(WebView.HitTestResult.IMAGE_TYPE))
    }

    @Test
    fun `initiateTtsPlayback chooses web extraction for vertical mode and callback for paginated mode`() {
        val webView = mockk<WebView>(relaxed = true)
        var paginatedStarts = 0

        initiateTtsPlayback(RenderMode.VERTICAL_SCROLL, webView, 12L) { paginatedStarts++ }
        initiateTtsPlayback(RenderMode.PAGINATED, webView, 12L) { paginatedStarts++ }

        verify { webView.evaluateJavascript("window.TtsBridgeHelper?.extractAndRelayText('12')", any()) }
        assertEquals(1, paginatedStarts)
    }

    @Test
    fun `reader tool metadata has stable unique names and categories`() {
        assertEquals(ReaderTool.entries.size, ReaderTool.entries.map { it.name }.toSet().size)
        assertTrue(ReaderTool.entries.any { it.category == "Top Bar" })
        assertTrue(ReaderTool.entries.any { it.category == "Bottom Bar" })
        assertTrue(ReaderTool.entries.any { it.category == "Overflow Menu" })
        assertEquals("Top Bar", ReaderTool.SCREEN_ORIENTATION.category)
        assertEquals("Top Bar", ReaderTool.BRIGHTNESS.category)
        // Hidden-by-default reading aid: a bar tool, so a reader can put it in either bar.
        assertEquals("Top Bar", ReaderTool.PERCEPTION_LINES.category)
        assertTrue(ReaderTool.PERCEPTION_LINES in SharedMobileEpubToolbarTools)
    }

    @Test
    fun `reader toolbar reset defaults match first-run toolbar defaults`() {
        if (isModBuild) {
            assertEquals(listOf(ReaderTool.SEARCH, ReaderTool.FORMAT, ReaderTool.TTS_CONTROLS), defaultReaderToolOrder().take(3))
            assertTrue(defaultReaderBottomTools().isEmpty())
        } else {
            assertEquals(ReaderTool.entries.toList(), defaultReaderToolOrder())
            assertEquals(ReaderTool.entries.filter { it.category == "Bottom Bar" }.map { it.name }.toSet(), defaultReaderBottomTools())
        }

        val defaultItems = buildSharedEpubToolbarItems(
            preferences = ReaderToolbarPreferences(
                hiddenToolIds = defaultReaderHiddenTools().mapNotNullTo(mutableSetOf()) { ReaderTool.fromId(it)?.id },
                toolOrder = defaultReaderToolOrder(),
                bottomToolIds = defaultReaderBottomTools().mapNotNullTo(mutableSetOf()) { ReaderTool.fromId(it)?.id },
            ),
            toolbarTools = epubToolbarTools,
            availableTools = ReaderTool.entries.toSet(),
        )

        assertEquals(
            SharedToolbarSection.HIDDEN,
            defaultItems.single { it.toolId == ReaderTool.SCREEN_ORIENTATION.id }.section
        )
        assertEquals(
            SharedToolbarSection.HIDDEN,
            defaultItems.single { it.toolId == ReaderTool.BRIGHTNESS.id }.section
        )
        assertEquals(
            if (isModBuild) SharedToolbarSection.HIDDEN else SharedToolbarSection.BOTTOM,
            defaultItems.single { it.toolId == ReaderTool.SLIDER.id }.section
        )
        assertTrue(defaultItems.any { it.type == SharedToolbarFlatItemType.MORE_TOOL && it.toolId == ReaderTool.FILE_INFO.id })
    }

    @Test
    fun `epub overflow sections end at auto scroll when tts submenu and file info are hidden`() {
        val sections = epubOverflowMenuSections(
            hiddenTools = setOf(
                ReaderTool.TTS_SETTINGS.name,
                ReaderTool.TTS_REPLACEMENTS.name,
                ReaderTool.BOOK_REPLACEMENTS.name
            ),
            hasHiddenToolbarTools = false,
            hasToggleReflow = false,
            hasDeleteReflow = false,
            hasFileInfo = false
        )

        assertEquals(EpubOverflowMenuSection.AUTO_SCROLL, sections.last())
        assertTrue(EpubOverflowMenuSection.TTS_SETTINGS !in sections)
        assertTrue(EpubOverflowMenuSection.BOOK_REPLACEMENTS !in sections)
    }

    @Test
    fun `epub overflow sections expose book replacements when visible`() {
        val sections = epubOverflowMenuSections(
            hiddenTools = emptySet(),
            hasHiddenToolbarTools = false,
            hasToggleReflow = false,
            hasDeleteReflow = false,
            hasFileInfo = false
        )

        assertTrue(EpubOverflowMenuSection.BOOK_REPLACEMENTS in sections)
        assertTrue(sections.indexOf(EpubOverflowMenuSection.BOOK_REPLACEMENTS) < sections.indexOf(EpubOverflowMenuSection.TTS_SETTINGS))
    }

    @Test
    fun `epub overflow sections expose file info only when available and visible`() {
        val visibleSections = epubOverflowMenuSections(
            hiddenTools = emptySet(),
            hasHiddenToolbarTools = false,
            hasToggleReflow = false,
            hasDeleteReflow = false,
            hasFileInfo = true
        )
        val missingItemSections = epubOverflowMenuSections(
            hiddenTools = emptySet(),
            hasHiddenToolbarTools = false,
            hasToggleReflow = false,
            hasDeleteReflow = false,
            hasFileInfo = false
        )
        val hiddenSections = epubOverflowMenuSections(
            hiddenTools = setOf(ReaderTool.FILE_INFO.name),
            hasHiddenToolbarTools = false,
            hasToggleReflow = false,
            hasDeleteReflow = false,
            hasFileInfo = true
        )

        assertTrue(EpubOverflowMenuSection.FILE_INFO in visibleSections)
        assertEquals(EpubOverflowMenuSection.FILE_INFO, visibleSections.last())
        assertFalse(EpubOverflowMenuSection.FILE_INFO in missingItemSections)
        assertFalse(EpubOverflowMenuSection.FILE_INFO in hiddenSections)
    }
}

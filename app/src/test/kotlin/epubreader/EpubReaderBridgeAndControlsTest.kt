package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.isModBuild
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubToolbarTools
import io.github.fpqc.doxa.shared.ui.SharedToolbarFlatItem
import io.github.fpqc.doxa.shared.ui.SharedToolbarFlatItemType
import io.github.fpqc.doxa.shared.ui.SharedToolbarSection
import io.github.fpqc.doxa.shared.ui.sanitizeSharedToolbarPlaceholders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun `legacy defaults migrate to the live control layout`() {
        if (isModBuild) {
            assertEquals(listOf(ReaderTool.SEARCH, ReaderTool.FORMAT, ReaderTool.TTS_CONTROLS), defaultReaderToolOrder().take(3))
            assertTrue(defaultReaderBottomTools().isEmpty())
        } else {
            assertEquals(ReaderTool.entries.toList(), defaultReaderToolOrder())
            assertEquals(ReaderTool.entries.filter { it.category == "Bottom Bar" }.map { it.name }.toSet(), defaultReaderBottomTools())
        }

        val migrated = ControlLayout.fromLegacy(
            epubReaderToolbarPreferences(defaultReaderHiddenTools(), defaultReaderToolOrder(), defaultReaderBottomTools())
        )
        assertEquals(Place.SHADE, migrated.home(ReaderTool.SCREEN_ORIENTATION.control))
        assertEquals(Place.SHADE, migrated.home(ReaderTool.BRIGHTNESS.control))
        assertEquals(Place.SHADE, migrated.home(ReaderTool.FILE_INFO.control))
        assertFalse(ReaderTool.SLIDER.control in migrated.groups.values.flatten())
    }
}

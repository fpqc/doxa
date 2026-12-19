package io.github.fpqc.doxa.epubreader

import android.content.Context
import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.Shelf
import io.github.fpqc.doxa.ShelfType
import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class BookStylesTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val styles = BookStyles(context)
    private fun book(id: String, type: FileType = FileType.EPUB) = RecentFileItem(id, null, type, id, 0L)
    private val all = FormatTab.entries.toSet()
    private val shelf = Shelf("s", "Series", ShelfType.MANUAL, listOf(book("nested")),
        directBooks = listOf(book("a"), book("b"), book("b"), book("c", FileType.TXT), book("pdf", FileType.PDF)))

    @Test fun oneBatchExcludesSourceChildrenAndDuplicatesAndUndoesAbsence() {
        val original = styles.base("b")
        val source = original.copy(text = original.text.copy(customPath = "path.ttf", fontWeight = 700,
            lineHeight = 1.7f, spreadGapDp = 14f, textAlign = ReaderTextAlign.RIGHT), themeId = "night", transparency = .3f)
        val plan = styles.preview("a", source, shelf.directBooks, all)
        assertEquals(2, plan.eligible)
        assertEquals(2, plan.count(true))
        val undo = requireNotNull(plan.applyToBooks(true))
        for (id in listOf("b","c")) assertEquals(source, styles.base(id))
        for (id in listOf("a","nested","pdf","later")) assertEquals(original, styles.base(id))
        assertEquals(0, styles.preview("a", source, shelf.directBooks, all).count(false))
        assertEquals(2, undo.restore())
        assertEquals(original, styles.base("b"))
        assertEquals(0, styles.preview("a", source, shelf.directBooks, all).customized)
    }

    @Test fun copiesNeverTrackSourceOrSiblingEdits() {
        saveLocalThemeId(context, "a", "paper")
        val plan = styles.preview("a", styles.base("a"), shelf.directBooks, all)
        assertEquals(2, requireNotNull(plan.applyToBooks(true)).count)
        saveLocalThemeId(context, "a", "sepia")
        assertEquals("paper", styles.base("b").themeId)
        saveLocalThemeId(context, "b", "dark")
        assertEquals("paper", styles.base("c").themeId)
        assertEquals("sepia", styles.base("a").themeId)
    }

    @Test fun skipProtectsEvenUnrelatedLocalValuesAndUndoDoesNotReplaceNewEdits() {
        saveLocalThemeId(context, "b", "paper")
        val source = styles.base(null).copy(themeId = "sepia")
        val plan = styles.preview("a", source, shelf.directBooks, all)
        assertEquals(1, plan.customized)
        assertEquals(1, plan.count(true))
        val undo = requireNotNull(plan.applyToBooks(true))
        assertEquals("paper", styles.base("b").themeId)
        saveLocalThemeId(context, "c", "newer")
        assertEquals(0, undo.restore())
        assertEquals("newer", styles.base("c").themeId)
        assertNull(plan.applyToBooks(false))
    }

    @Test fun overridesAreSparseAndClearingRevealsTheCopiedStyle() {
        val original = styles.base(null)
        val source = original.copy(text = original.text.copy(fontSize = 1.3f, fontWeight = 500, lineHeight = 2f))
        styles.setOverrides(mapOf(StyleField.Size to 1.6f, StyleField.Theme to "paper"))
        val undo = requireNotNull(styles.preview("a", source, shelf.directBooks, setOf(FormatTab.Character)).applyToBooks(false))
        val target = styles.effective("b")
        assertEquals(1.6f, target.text.fontSize)
        assertEquals(500, target.text.fontWeight)
        assertEquals(original.text.lineHeight, target.text.lineHeight)
        assertEquals(1.6f, styles.effective("outside").text.fontSize)
        styles.setOverrides(mapOf(StyleField.Size to null))
        assertEquals(1.3f, styles.effective("b").text.fontSize)
        assertEquals("paper", styles.effective("b").themeId)
        undo.restore()
        assertEquals(original, styles.base(null))
    }

    @Test fun scopeIsAnEditorAndMaskedEditsAreRestoredAfterClear() {
        val a = StyleEditor(context, "a")
        val defaults = styles.base(null)
        a.format.currentFontSizeEm = 1.4f
        a.editGlobal(true)
        assertTrue(a.overrides.isEmpty())
        a.format.currentFontSizeEm = 1.9f
        a.theme.select("night")
        a.editGlobal(false)
        assertEquals(setOf(StyleField.Size, StyleField.Theme), a.overrides.keys)
        assertEquals(1.9f, StyleEditor(context, "b").displayed.text.fontSize)
        a.format.currentFontSizeEm = 1.6f
        a.theme.select("paper")
        a.flush()
        assertEquals(1, a.notice)
        assertEquals(1.9f, a.displayed.text.fontSize)
        assertEquals("night", a.displayed.themeId)
        a.clear(listOf(StyleField.Size))
        assertEquals(1.6f, a.displayed.text.fontSize)
        assertEquals("night", a.displayed.themeId)
        val library = StyleEditor(context, null)
        library.clear(listOf(StyleField.Theme))
        assertEquals("paper", StyleEditor(context, "a").displayed.themeId)
        assertEquals(defaults, styles.effective("b"))
    }

    @Test fun everyFieldRoundTripsIncludingFontPair() {
        val base = styles.base(null)
        val other = BookStyle(base.text.copy(font = ReaderFont.LORA, fontWeight = 600, fontSize = 2f,
            letterSpacing = .2f, lineHeight = 1.5f, imageSize = .8f, spreadGapDp = 18f,
            horizontalMargin = .7f, verticalMargin = .4f, paragraphGap = 2f, textAlign = ReaderTextAlign.LEFT), "ink", .2f)
        styles.setOverrides(StyleField.entries.associateWith(other::value))
        assertEquals(other, styles.effective("a"))
        assertEquals(base, styles.base("a"))
        styles.setOverrides(StyleField.entries.associateWith { null })
        assertEquals(base, styles.effective("a"))
    }
}

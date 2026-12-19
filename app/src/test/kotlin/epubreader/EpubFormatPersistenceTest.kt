package io.github.fpqc.doxa.epubreader

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class EpubFormatPersistenceTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private fun open(id: String = "a") = EpubReaderFormatState(context, id)

    @Test fun immediateSwitchInheritsPendingGlobalChanges() {
        val global = open().switchTo(false)
        global.selectFont(ReaderFont.ORIGINAL, "my fonts/custom.ttf")
        global.currentFontSizeEm = 1.3f
        global.currentHorizontalMargin = 0.9f
        global.currentVerticalMargin = 0.8f
        global.currentLetterSpacing = 0.05f
        global.currentLineHeight = 1.4f
        global.currentImageSize = 1.2f
        global.currentParagraphGap = 1.8f
        global.currentFontWeight = 600
        global.currentSpreadGapDp = 24f
        global.currentTextAlign = ReaderTextAlign.JUSTIFY
        val local = global.switchTo(true)
        assertTrue(open().isLocal)
        assertEquals(global.snapshot(), local.snapshot())
        assertEquals(global.snapshot(), open("b").snapshot())
        assertSame(local, local.switchTo(true))
    }

    @Test fun switchingBackKeepsEachBooksChoiceAndResetPrivate() {
        val global = open().switchTo(false)
        global.selectFont(ReaderFont.LORA, null)
        val local = global.switchTo(true)
        local.selectFont(ReaderFont.ORIGINAL, "book.ttf")
        local.currentFontWeight = 500
        val restored = local.switchTo(false)
        assertFalse(open().isLocal)
        assertEquals(global.snapshot(), restored.snapshot())
        restored.selectFont(ReaderFont.LATO, null)
        val again = restored.switchTo(true)
        assertEquals(local.snapshot(), again.snapshot())
        again.reset()
        again.flush()
        assertEquals(again.snapshot(), open().snapshot())
        assertEquals(ReaderFont.LATO, open("b").currentFontFamily)
        assertTrue(open("b").isLocal)
    }

    @Test fun localEditsDoNotFreezeUnrelatedFieldsAndTabResetStaysLocal() {
        val state = open()
        assertTrue(state.isLocal)
        state.currentFontWeight = 700
        state.flush()
        val global = open("b").switchTo(false)
        global.currentLineHeight = 1.8f
        global.flush()
        val reopened = open()
        assertEquals(1.8f, reopened.currentLineHeight)
        assertEquals(700, reopened.currentFontWeight)
        reopened.currentParagraphGap = 2f
        reopened.reset(FormatTab.Character)
        assertEquals(2f, reopened.currentParagraphGap)
        reopened.currentFontWeight = 600
        reopened.reset(FormatTab.Paragraph)
        assertEquals(600, reopened.currentFontWeight)
    }

    @Test fun finalFlushIncludesChangesAfterLastObservedSnapshot() {
        val state = open()
        state.flush()
        state.currentSpreadGapDp = 12f
        state.selectFont(ReaderFont.LEXEND, null)
        state.flush()
        assertEquals(state.snapshot(), open().snapshot())
    }
}

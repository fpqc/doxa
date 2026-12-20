package io.github.fpqc.doxa.shared.ui

import androidx.compose.ui.graphics.Color
import io.github.fpqc.doxa.shared.ReaderTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class StyleThemeCopyTest {
    @Test fun editingFromOneBookKeepsTheOriginalSwatchForOtherBooks() {
        val original = ReaderTheme("reader_theme_2", "Paper", Color.White, Color.Black, false, isCustom = true)
        val edit = original.copy(backgroundColor = Color.Yellow)
        val (themes, selected) = saveThemeChoice(listOf(original), edit, "Copy")
        assertEquals(original, themes.first())
        assertNotEquals(original.id, selected)
        assertEquals(edit.copy(id = selected, name = "Paper (Copy)"), themes.last())
        assertEquals(listOf(edit) to original.id, saveThemeChoice(listOf(original), edit, null))
        assertEquals(listOf(edit) to original.id, saveThemeChoice(emptyList(), edit, "Copy"))
    }
}

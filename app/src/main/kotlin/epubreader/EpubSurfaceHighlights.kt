package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.shared.ReaderLocator

/** Both renderers edit the annotation session's live list. Never persist an
 * intermediate recolor without the style selected in the same operation. */
internal class EpubSurfaceHighlights(
    private val highlights: MutableList<UserHighlight>,
    private val navigation: EpubReaderNavigationState,
) {
    inline fun nearby(chapter: () -> Int?): List<UserHighlight> {
        if (highlights.isEmpty()) return emptyList()
        val current = chapter() ?: return emptyList()
        return highlights.filter { it.chapterIndex in current - 1..current + 1 }
    }

    fun create(
        cfi: String, text: String, token: String, locator: ReaderLocator, style: HighlightStyle,
        fallbackChapter: Int,
    ) {
        val chapter = locator.chapterIndex ?: fallbackChapter
        val (color, argb) = highlightColorFromToken(token)
        processAndAddHighlight(
            newCfi = cfi,
            newText = text,
            newColor = color,
            chapterIndex = chapter,
            currentList = highlights,
            locator = locator,
            newColorArgb = argb,
            newStyle = style,
        )
        if (navigation.pendingNoteForNewHighlight) navigation.requestHighlightNote(highlights.last())
    }

    fun recolor(id: String, argb: Int, style: HighlightStyle) {
        val index = highlights.indexOfFirst { it.id == id }
        if (index < 0) return
        val updated = highlights[index].recoloredTo(argb)
        highlights[index] = if (updated.style == style) updated else updated.copy(style = style)
    }

    fun delete(cfi: String) {
        highlights.firstOrNull { it.cfi == cfi }?.let { highlights.remove(it) }
    }

    fun repair(repaired: List<UserHighlight>) {
        for (updated in repaired) {
            val index = highlights.indexOfFirst { it.id == updated.id }
            if (index >= 0 && highlights[index] != updated) highlights[index] = updated
        }
    }
}

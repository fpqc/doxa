package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.text.TextLayoutResult

@Stable
internal class RsvpWordHitRegistry {
    private class Entry(
        val chapterIndex: Int,
        val block: TextContentBlock,
        val layoutProvider: () -> TextLayoutResult?,
        val coordinates: LayoutCoordinates,
    )

    private val entries = LinkedHashMap<String, Entry>()

    fun register(
        chapterIndex: Int,
        block: TextContentBlock,
        layoutProvider: () -> TextLayoutResult?,
        coordinates: LayoutCoordinates,
    ) {
        if (!coordinates.isAttached) return
        entries["$chapterIndex:${block.blockIndex}:${block.startCharOffsetInSource}"] =
            Entry(chapterIndex, block, layoutProvider, coordinates)
        if (entries.size > 128) pruneDetached()
    }

    fun hitTestWord(windowOffset: Offset): Locator? {
        pruneDetached()
        for (entry in entries.values) {
            if (!entry.coordinates.boundsInWindow().contains(windowOffset)) continue

            val layout = entry.layoutProvider() ?: continue
            val text = layout.layoutInput.text.text
            if (text.isEmpty()) continue

            val local = entry.coordinates.windowToLocal(windowOffset)
            if (local.x < -6f || local.y < 0f ||
                local.y > layout.size.height.toFloat() ||
                local.x > layout.size.width.toFloat() + 6f
            ) continue

            val line = layout.getLineForVerticalPosition(local.y).coerceIn(0, layout.lineCount - 1)
            if (local.y !in layout.getLineTop(line)..layout.getLineBottom(line)) continue
            if (local.x !in (layout.getLineLeft(line) - 6f)..(layout.getLineRight(line) + 6f)) continue

            val rawOffset = layout.getOffsetForPosition(local).coerceIn(0, text.lastIndex)
            val wordStart = resolveTappedWordStartOffset(text, rawOffset) ?: continue
            return Locator(
                entry.chapterIndex,
                entry.block.blockIndex,
                entry.block.startCharOffsetInSource + wordStart,
            )
        }
        return null
    }

    private fun pruneDetached() {
        entries.values.removeAll { !it.coordinates.isAttached }
    }
}

internal fun resolveTappedWordStartOffset(text: String, charIndex: Int): Int? {
    if (text.isEmpty() || charIndex !in text.indices) return null

    var idx = charIndex
    if (text[idx].isWhitespace()) {
        if (idx > 0 && !text[idx - 1].isWhitespace()) {
            idx -= 1
        } else {
            return null
        }
    }

    if (idx > 0 && text[idx].isLowSurrogate() && text[idx - 1].isHighSurrogate()) {
        idx -= 1
    }
    val cp = Character.codePointAt(text, idx)
    if (isCjkCodePoint(cp)) return idx

    while (idx > 0 && !text[idx - 1].isWhitespace()) {
        idx -= 1
    }
    return idx
}

private fun isCjkCodePoint(cp: Int): Boolean =
    cp in 0x3040..0x309F ||
        cp in 0x30A0..0x30FF ||
        cp in 0x4E00..0x9FFF ||
        cp in 0x3400..0x4DBF ||
        cp in 0xF900..0xFAFF ||
        cp in 0xAC00..0xD7AF

internal val LocalRsvpWordHitRegistry: ProvidableCompositionLocal<RsvpWordHitRegistry?> =
    staticCompositionLocalOf { null }

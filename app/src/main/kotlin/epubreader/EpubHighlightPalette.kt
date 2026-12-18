package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One editor for the drawer, notes and both native selection menus. */
internal class EpubHighlightPalette(
    initial: List<Int>,
    private val persist: (List<Int>) -> Unit,
) {
    constructor(context: Context) : this(loadHighlightPalette(context), { saveHighlightPalette(context, it) })

    var colors by mutableStateOf(initial.toList())
        private set

    var visible by mutableStateOf(false)
        private set

    fun open() { visible = true }
    fun dismiss() { visible = false }

    fun save(palette: List<Int>) {
        dismiss()
        if (palette.size != colors.size || palette == colors) return
        colors = palette.toList()
        persist(colors)
    }
}

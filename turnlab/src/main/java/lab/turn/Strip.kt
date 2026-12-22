package lab.turn

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import kotlin.math.roundToInt

// Move the already recorded child layers together. No snapshot or layout
// invalidation between ticks. Rebind one offscreen slot after each turn.
internal class Strip(val inPager: Boolean = false, val drawn: (Int, Int) -> Unit) {
    var position = 0f
        private set
    private val nodes = mutableListOf<Page>()

    fun moveTo(value: Float) {
        position = value
        for (page in nodes) page.invalidateDraw()
    }

    private inner class Page(var index: Int) : Modifier.Node(), DrawModifierNode {
        override fun onAttach() { nodes.add(this) }
        override fun onDetach() { nodes.remove(this) }
        override fun ContentDrawScope.draw() {
            // Pager already placed each slot one page apart. At a rounded
            // full width the translated incoming slot is exactly centered.
            val x = (((if (inPager) 0 else index) - position) * size.width).roundToInt()
            if (inPager || kotlin.math.abs(x) < size.width) {
                translate(left = x.toFloat()) { this@draw.drawContent() }
                drawn(index, x)
            }
        }
    }

    private data class Element(val strip: Strip, val index: Int) : ModifierNodeElement<Page>() {
        override fun create() = strip.Page(index)
        override fun update(node: Page) { node.index = index }
    }

    fun page(index: Int): Modifier = Element(this, index)
}

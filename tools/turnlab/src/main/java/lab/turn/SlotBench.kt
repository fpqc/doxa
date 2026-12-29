package lab.turn

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.*

// Three full-width pages, one item type, up to seven inactive slots as in LazyLayout.
// Hold the same content lambda for a given index across measures.
internal class SlotBench : RemeasurementModifier {
    var page by mutableIntStateOf(1)
    private lateinit var owner: Remeasurement
    override fun onRemeasurementAvailable(remeasurement: Remeasurement) {
        owner = remeasurement
    }

    fun move(target: Int, deferred: Boolean) {
        page = target
        if (!deferred) owner.forceRemeasure()
    }

    @Composable
    fun Render(content: @Composable (Int) -> Unit) {
        val state = remember { SubcomposeLayoutState(SubcomposeSlotReusePolicy(7)) }
        val items = remember(content) {
            List<@Composable () -> Unit>(6) { index -> { content(index) } }
        }
        SubcomposeLayout(state, Modifier.fillMaxSize().then(this)) { constraints ->
            val center = page
            val children = listOf(center, center - 1, center + 1).map { index ->
                subcompose(index, items[index]).single().measure(constraints)
            }
            val width = constraints.maxWidth
            layout(width, constraints.maxHeight) {
                children[1].placeWithLayer(-width, 0)
                children[0].placeWithLayer(0, 0)
                children[2].placeWithLayer(width, 0)
            }
        }
    }
}

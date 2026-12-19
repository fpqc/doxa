package io.github.fpqc.doxa.epubreader

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderControlTest {
    @get:Rule val ui = createComposeRule()

    private val a = Control("fixture.toggle")
    private val b = Control("fixture.command")
    private val layout = ControlLayout(Place.entries.associateWith {
        if (it == Place.SHADE) listOf(a, b) else emptyList()
    }, setOf(a, b))

    @Test fun dragReordersTheDraftWithoutExecutingTheControl() {
        var saved: ControlLayout? = null
        var pressed = false
        ui.setContent {
            MaterialTheme {
                ControlEditor("Preview", ControlPanel(layout, mapOf(
                    a to ReaderAction(a, "First", Icons.Default.Info) { pressed = true },
                    b to ReaderAction(b, "Second", Icons.Default.Info) { pressed = true }
                )), BarSpace(2, 3), {}, { saved = it })
            }
        }
        val first = ui.onNodeWithContentDescription("First")
        val second = ui.onNodeWithContentDescription("Second")
        val delta = second.fetchSemanticsNode().boundsInRoot.center - first.fetchSemanticsNode().boundsInRoot.center
        first.performTouchInput {
            down(center)
            advanceEventTime(800)
            moveTo(center + delta, 200)
            up()
        }
        ui.waitForIdle()
        assertTrue(second.fetchSemanticsNode().boundsInRoot.top < first.fetchSemanticsNode().boundsInRoot.top)
        assertNull(saved)
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        ui.onNodeWithText(context.getString(io.github.fpqc.doxa.R.string.action_done)).performClick()
        ui.runOnIdle {
            assertEquals(listOf(b, a), saved?.get(Place.SHADE))
            assertFalse(pressed)
        }
    }

    @Test fun moveAndUndoRevealTheSelectedToolInALongList() {
        val keys = List(24) { Control("test.$it") }
        val long = ControlLayout(Place.entries.associateWith {
            if (it == Place.SHADE) keys else emptyList()
        }, keys.toSet())
        val panel = ControlPanel(long, keys.associateWith { ReaderAction(it, it.id, Icons.Default.Info) { fail() } })
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        ui.setContent { MaterialTheme { ControlEditor("Long", panel, BarSpace(2, 3), {}, {}) } }
        val selected = ui.onNodeWithContentDescription(keys.first().id)
        selected.performClick()
        ui.onNodeWithText(context.getString(io.github.fpqc.doxa.R.string.qs_move)).performClick()
        ui.onNodeWithText(context.getString(io.github.fpqc.doxa.R.string.qs_after, keys.last().id))
            .performScrollTo().performClick()
        ui.waitForIdle()
        selected.assertIsDisplayed()
        ui.onNodeWithContentDescription(keys.last().id).assertIsDisplayed()
        ui.onNodeWithContentDescription(context.getString(io.github.fpqc.doxa.R.string.qs_undo)).performClick()
        ui.waitForIdle()
        selected.assertIsDisplayed()
        ui.onNodeWithContentDescription(keys[1].id).assertIsDisplayed()
    }

    @Test fun toggleStaysOpenAndPickerDismisses() {
        var pressed = 0
        var shown by mutableStateOf(true)
        ui.setContent {
            MaterialTheme {
                if (shown) QuickShade(ControlPanel(layout, mapOf(
                    a to ReaderAction(a, "Toggle", Icons.Default.Info, checked = false) { pressed++ },
                    b to ReaderAction(b, "Picker", Icons.Default.Info) { pressed++ },
                )), emptyList(), 0.dp, 0, { shown = false }, {}, {})
            }
        }
        ui.onNodeWithText("Toggle").performClick()
        ui.onNodeWithTag("ReaderQuickShade").assertExists()
        ui.onNodeWithText("Picker").performClick()
        ui.onNodeWithTag("ReaderQuickShade").assertDoesNotExist()
        assertEquals(2, pressed)
    }
}

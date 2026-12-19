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

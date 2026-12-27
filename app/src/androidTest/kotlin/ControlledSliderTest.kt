package io.github.fpqc.doxa

import androidx.compose.material3.Slider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import io.github.fpqc.doxa.shared.ui.rememberControlledSliderState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ControlledSliderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun stepsExternalResetsAndRangeChangesStayInSync() {
        val setting = mutableStateOf(10f)
        val max = mutableStateOf(100f)
        var thumb = -1f
        var finished = 0
        compose.setContent {
            Slider(
                state = rememberControlledSliderState(setting.value, 0f..max.value, steps = 9),
                onValueChange = { setting.value = it },
                onValueChangeFinished = { finished++ },
                modifier = Modifier.testTag("slider"),
                thumb = { thumb = it.value },
            )
        }
        compose.onNodeWithTag("slider").performSemanticsAction(SemanticsActions.SetProgress) { it(58f) }
        compose.runOnIdle {
            assertEquals(60f, thumb, 0.001f)
            assertEquals(1, finished)
            setting.value = 30f
        }
        compose.runOnIdle {
            assertEquals(30f, thumb, 0.001f)
            max.value = 20f
            setting.value = 14f
        }
        compose.runOnIdle {
            assertEquals(14f, thumb, 0.001f)
            assertEquals(1, finished)
        }
    }
}

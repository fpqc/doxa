package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ExternalCopyDialogTest {
    @get:Rule val compose = createComposeRule()

    private val copy = PendingExternalFileRemoval("test", "file:///unused/example.pdf")
    private val first = ExternalCopyPrompt(copy)
    private var prompt by mutableStateOf<ExternalCopyPrompt?>(first)
    private val answers = mutableListOf<Triple<ExternalCopyPrompt, Boolean, Boolean>>()

    private fun show() {
        compose.setContent {
            MaterialTheme {
                prompt?.let { current ->
                    ExternalCopyDialog(current) { request, keep, remember ->
                        answers.add(Triple(request, keep, remember))
                        prompt = null
                    }
                }
            }
        }
        compose.onNode(isToggleable()).assertIsOff()
    }

    private fun click(label: Int) {
        val text = InstrumentationRegistry.getInstrumentation().targetContext.getString(label)
        compose.onNodeWithText(text).performClick()
    }

    private fun expect(request: ExternalCopyPrompt, keep: Boolean, remember: Boolean) {
        compose.onNode(isToggleable()).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(Triple(request, keep, remember)), answers) }
    }

    @Test fun backAlwaysKeepsWithoutRememberingEvenWhenChecked() {
        show()
        compose.onNode(isToggleable()).performClick().assertIsOn()
        Espresso.pressBack()
        expect(first, keep = true, remember = false)
    }

    @Test fun explicitRemoveAppliesOnlyOnceByDefault() {
        show()
        click(R.string.external_file_delete)
        expect(first, keep = false, remember = false)
    }

    @Test fun explicitRemoveRemembersOnlyWhenChecked() {
        show()
        compose.onNode(isToggleable()).performClick().assertIsOn()
        click(R.string.external_file_delete)
        expect(first, keep = false, remember = true)
    }

    @Test fun replacementPromptForSameCopyStartsUnchecked() {
        show()
        compose.onNode(isToggleable()).performClick().assertIsOn()
        val replacement = ExternalCopyPrompt(copy)
        compose.runOnIdle { prompt = replacement }
        compose.onNode(isToggleable()).assertIsOff()
        click(R.string.external_file_keep)
        expect(replacement, keep = true, remember = false)
    }
}

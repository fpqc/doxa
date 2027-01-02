package io.github.fpqc.doxa

import android.content.res.Configuration
import android.os.Build
import android.view.WindowInsets
import android.view.inspector.WindowInspector
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry

/** Exercise the sheet's own window. A focused field can still be hidden behind the IME. */
internal fun ComposeTestRule.editAnnotation(draft: String, action: String, replace: Boolean = false) {
    val field = onNode(hasSetTextAction())
    field.performTouchInput { click() }
    if (replace) field.performTextReplacement(draft) else field.performTextInput(draft)
    if (Build.VERSION.SDK_INT < 30) return

    val config = InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration
    if (config.keyboard != Configuration.KEYBOARD_NOKEYS && config.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO) return

    val maxGap = with(density) { 48.dp.toPx() }
    val ime = WindowInsets.Type.ime()
    fun keyboardTop(): Int? = runOnUiThread {
        val window = WindowInspector.getGlobalWindowViews().firstOrNull { it.hasWindowFocus() }
        val insets = window?.rootWindowInsets ?: return@runOnUiThread null
        if (insets.isVisible(ime)) window.height - insets.getInsets(ime).bottom else null
    }
    waitUntil(6_000) { keyboardTop() != null }
    waitUntil(6_000) {
        val top = keyboardTop() ?: return@waitUntil false
        val bounds = field.fetchSemanticsNode().boundsInWindow
        bounds.height > 0 && top - bounds.bottom in -1f..maxGap
    }
    onNodeWithText(action).assertDoesNotExist()
    onNodeWithText(draft).assertIsDisplayed()
    runOnUiThread {
        WindowInspector.getGlobalWindowViews().first { it.hasWindowFocus() }
            .windowInsetsController?.hide(ime)
    }
    // Insets clear and the action can reappear before the draft is back in view.
    waitUntil(6_000) {
        keyboardTop() == null && onNodeWithText(action).isDisplayed() && onNodeWithText(draft).isDisplayed()
    }
}

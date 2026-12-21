package io.github.fpqc.doxa.feedback

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import io.github.fpqc.doxa.R
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SupportProjectScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun cartoonOnlyOffersBackNavigation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var returned = false
        compose.setContent { SupportProjectScreen { returned = true } }

        compose.onNodeWithContentDescription(context.getString(R.string.support_mouse_description))
            .assertIsDisplayed()
        compose.onAllNodesWithText("", substring = true).assertCountEquals(0)
        compose.onAllNodes(hasClickAction()).assertCountEquals(1)
        compose.onNodeWithContentDescription(context.getString(R.string.action_back)).performClick()
        compose.runOnIdle { assertTrue(returned) }
    }
}

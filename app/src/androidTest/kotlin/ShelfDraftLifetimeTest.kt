package io.github.fpqc.doxa

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ShelfDraftLifetimeTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var nav: NavHostController
    private var draft by mutableStateOf(LibraryShelves.AddDraft("a", setOf("one")))
    private var visible by mutableStateOf(true)
    private val cancellations = mutableListOf<Any>()

    private fun show(): StateRestorationTester {
        val restore = StateRestorationTester(compose)
        restore.setContent {
            val controller = rememberNavController()
            nav = controller
            NavHost(controller, startDestination = SharedMobileAppDestination.MAIN.route) {
                composable(SharedMobileAppDestination.MAIN.route) {
                    ShelfDraftLifetime(controller, draft, visible) { cancellations.add(it.session) }
                }
                composable(SharedMobileAppDestination.SETTINGS.route) {}
            }
        }
        compose.waitForIdle()
        return restore
    }

    @Test fun restorationKeepsDraftButLeavingMainRouteCancelsOnlyCurrentSession() {
        val restore = show()
        restore.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertTrue(cancellations.isEmpty())
            draft = LibraryShelves.AddDraft("a", setOf("one"))
        }
        compose.runOnIdle {
            assertTrue(cancellations.isEmpty())
            nav.navigate(SharedMobileAppDestination.SETTINGS.route)
        }
        compose.runOnIdle {
            assertEquals(listOf(draft.session), cancellations)
        }
    }

    @Test fun losingTheTargetCancelsOnceAndUnregistersTheRouteListener() {
        show()
        compose.runOnIdle { visible = false }
        compose.runOnIdle {
            assertEquals(listOf(draft.session), cancellations)
            nav.navigate(SharedMobileAppDestination.SETTINGS.route)
        }
        compose.runOnIdle { assertEquals(listOf(draft.session), cancellations) }
    }
}

package io.github.fpqc.doxa.pdf

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PdfDocumentMountTest {
    @get:Rule val compose = createComposeRule()
    private val uri = Uri.parse("content://fixture/paper.pdf")

    @Test fun switchingFromTemporaryToLibraryTabResetsTheSameUriBeforeOpening() {
        val requested = mutableStateOf("temporary")
        val initialPage = mutableStateOf(3)
        lateinit var mounted: PdfDocumentMount
        compose.setContent {
            mounted = rememberPdfDocumentMount(uri, requested.value, null, initialPage.value)
        }
        val first = compose.runOnIdle {
            assertNull(mounted.resolvedId.value)
            mounted.resolvedId.value = "temporary"
            mounted.selectedBox.value = "box-a"
            mounted.pendingPage.value = 19
            mounted.pendingSpreadPage.value = 18
            mounted.ready.value = true
            mounted.restored.value = true
            mounted.password.value = "retry"
            initialPage.value = 5
            mounted
        }
        compose.runOnIdle {
            assertSame(first, mounted)
            assertTrue(mounted.restored.value)
            assertEquals(19, mounted.pendingPage.value)
            assertEquals(18, mounted.pendingSpreadPage.value)
            requested.value = "library"
        }
        compose.runOnIdle {
            assertNotSame(first, mounted)
            assertNotSame(first.textBoxState, mounted.textBoxState)
            assertEquals("library", mounted.requestedId)
            assertNull(mounted.resolvedId.value)
            assertNull(mounted.selectedBox.value)
            assertNull(mounted.password.value)
            assertEquals(5, mounted.pendingPage.value)
            assertNull(mounted.pendingSpreadPage.value)
            mounted.pendingSpreadPage.value = 6
            first.pendingSpreadPage.value = null
            assertEquals(6, mounted.pendingSpreadPage.value)
            assertFalse(mounted.ready.value)
            assertFalse(mounted.restored.value)
            assertEquals("box-a", first.selectedBox.value)
        }
    }

    @Test fun restoringTheSamePaneRetainsOnlySaveableSelectionAndPosition() {
        val restore = StateRestorationTester(compose)
        lateinit var mounted: PdfDocumentMount
        restore.setContent {
            mounted = rememberPdfDocumentMount(uri, "A", "A", 3)
        }
        val first = compose.runOnIdle {
            mounted.pendingPage.value = 9
            mounted.pendingSpreadPage.value = 8
            mounted.selectedBox.value = "box-a"
            mounted.ready.value = true
            mounted.restored.value = true
            mounted
        }
        restore.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertNotSame(first, mounted)
            assertEquals("A", mounted.resolvedId.value)
            assertEquals(9, mounted.pendingPage.value)
            assertNull(mounted.pendingSpreadPage.value)
            assertEquals("box-a", mounted.selectedBox.value)
            assertFalse(mounted.ready.value)
            assertFalse(mounted.restored.value)
        }
    }
}

package io.github.fpqc.doxa

import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.window.DialogWindowProvider
import org.junit.Rule
import org.junit.Test

class CloudCaptureTest {
    @get:Rule val compose = createComposeRule()

    @Test fun onlyFullOwnerLinkingNeedsExtraProtection() {
        val showing = mutableStateOf(false)
        lateinit var window: Window
        fun secure() = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        CloudInviteCode.encode(byteArrayOf(0, 0, 0, 1, 65, 66)).use { code ->
            compose.setContent {
                CloudWindow("Test", {}, fullOwnerLink = showing.value) {
                    window = (LocalView.current.parent as DialogWindowProvider).window
                    CloudInviteQr(code, description = "Test code")
                }
            }
            compose.runOnIdle { check(!secure()); showing.value = true }
            compose.runOnIdle { check(secure()); showing.value = false }
            compose.runOnIdle { check(!secure()) }
        }
    }
}

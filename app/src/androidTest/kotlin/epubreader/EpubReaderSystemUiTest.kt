package io.github.fpqc.doxa.epubreader

import android.content.res.Configuration
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.fpqc.doxa.ReaderSystemBarsEffect
import io.github.fpqc.doxa.shared.reader.MobileReaderSystemBarIconFlags
import io.github.fpqc.doxa.shared.reader.MobileReaderSystemBarsVisibility
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** MainActivity's edge-to-edge policy must survive reader disposal, including on the second visit. */
class EpubReaderSystemUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun exitingImmersiveReadingRestoresTheHostBeforeReentry() {
        val activity = compose.activity
        val showing = mutableStateOf(false)
        val chrome = mutableStateOf(false)
        val normal = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        val transient = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        lateinit var host: View
        val bars = compose.runOnUiThread {
            // Use a known host appearance even on a device whose system theme is dark.
            val hostStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            activity.enableEdgeToEdge(statusBarStyle = hostStyle, navigationBarStyle = hostStyle)
            val window = activity.window
            WindowCompat.getInsetsController(window, window.decorView).apply {
                show(WindowInsetsCompat.Type.systemBars())
                isAppearanceLightStatusBars = true
                isAppearanceLightNavigationBars = true
                systemBarsBehavior = normal
            }
        }
        compose.setContent {
            host = LocalView.current
            Box(Modifier.fillMaxSize())
            if (showing.value) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    EpubReaderSystemUiController(
                        window = activity.window,
                        view = host,
                        showBars = chrome.value,
                        readerBackground = Color.White,
                        systemUiMode = SystemUiMode.SYNC,
                    )
                }
            }
        }

        fun awaitBars(visible: Boolean) {
            compose.waitUntil(timeoutMillis = 5_000) {
                compose.runOnUiThread {
                    val insets = ViewCompat.getRootWindowInsets(host)
                    insets != null && !host.isLayoutRequested &&
                        insets.isVisible(WindowInsetsCompat.Type.statusBars()) == visible &&
                        insets.isVisible(WindowInsetsCompat.Type.navigationBars()) == visible
                }
            }
        }
        fun frame(): List<Int> {
            val origin = IntArray(2)
            host.getLocationInWindow(origin)
            return listOf(origin[0], origin[1], host.width, host.height)
        }
        awaitBars(true)
        val original = compose.runOnIdle { frame() }
        repeat(2) {
            compose.runOnIdle { showing.value = true }
            awaitBars(false)
            compose.runOnIdle {
                assertEquals(transient, bars.systemBarsBehavior)
                assertEquals(true, bars.isAppearanceLightStatusBars)
                assertEquals(false, bars.isAppearanceLightNavigationBars)
                chrome.value = true
            }
            awaitBars(true)
            compose.runOnIdle {
                assertEquals(false, bars.isAppearanceLightStatusBars)
                assertEquals(false, bars.isAppearanceLightNavigationBars)
                // MainActivity receives orientation changes without recreating the window.
                // Dispatch just that view event, leaving the device's rotation setting alone.
                val config = Configuration(activity.resources.configuration)
                config.orientation = if (config.orientation == Configuration.ORIENTATION_PORTRAIT) {
                    Configuration.ORIENTATION_LANDSCAPE
                } else {
                    Configuration.ORIENTATION_PORTRAIT
                }
                activity.window.decorView.dispatchConfigurationChanged(config)
            }
            compose.runOnIdle {
                assertEquals(false, bars.isAppearanceLightStatusBars)
                assertEquals(false, bars.isAppearanceLightNavigationBars)
                activity.window.decorView.dispatchConfigurationChanged(Configuration(activity.resources.configuration))
            }
            compose.runOnIdle {
                assertEquals(false, bars.isAppearanceLightStatusBars)
                assertEquals(false, bars.isAppearanceLightNavigationBars)
                chrome.value = false
            }
            awaitBars(false)
            compose.runOnIdle { showing.value = false }
            awaitBars(true)
            compose.runOnIdle {
                assertEquals(original, frame())
                assertEquals(normal, bars.systemBarsBehavior)
                assertEquals(true, bars.isAppearanceLightStatusBars)
                assertEquals(true, bars.isAppearanceLightNavigationBars)
            }
        }
    }

    @Test fun splitFocusHandoffKeepsTheOriginalHostAppearanceAndRestoresSwipeBehavior() {
        val activity = compose.activity
        val focused = mutableStateOf(1)
        val normal = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        val transient = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val bars = compose.runOnUiThread {
            val window = activity.window
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = normal
                isAppearanceLightStatusBars = true
                isAppearanceLightNavigationBars = false
            }
        }
        compose.setContent {
            val host = LocalView.current
            val split = MobileReaderSystemBarsVisibility(statusBarsVisible = true, navigationBarsVisible = false)
            if (focused.value == 1) {
                ReaderSystemBarsEffect(activity.window, host, split, MobileReaderSystemBarIconFlags(false, true))
            }
            if (focused.value == 2) {
                ReaderSystemBarsEffect(activity.window, host, split, MobileReaderSystemBarIconFlags(null, null))
            }
        }
        compose.runOnIdle {
            assertEquals(transient, bars.systemBarsBehavior)
            assertEquals(false, bars.isAppearanceLightStatusBars)
            assertEquals(true, bars.isAppearanceLightNavigationBars)
            focused.value = 2
        }
        compose.runOnIdle {
            assertEquals(transient, bars.systemBarsBehavior)
            assertEquals(true, bars.isAppearanceLightStatusBars)
            assertEquals(false, bars.isAppearanceLightNavigationBars)
            focused.value = 0
        }
        compose.runOnIdle {
            assertEquals(normal, bars.systemBarsBehavior)
            assertEquals(true, bars.isAppearanceLightStatusBars)
            assertEquals(false, bars.isAppearanceLightNavigationBars)
        }
    }
}

package io.github.fpqc.doxa

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubCloudTts
import io.github.fpqc.doxa.shared.ui.SharedMobileReaderTtsSettingsSheet
import io.github.fpqc.doxa.tts.AndroidSharedMobileEpubCloudTts
import io.github.fpqc.doxa.tts.SharedMobileEpubTtsAdapter
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SharedVoiceCacheFilterTest {
    @get:Rule val compose = createComposeRule()

    @Test fun tappingTheReadOnlyCacheFieldSelectsAnotherVoice() {
        var requestedVoice = ""
        lateinit var cacheLabel: String
        compose.setContent {
            val context = LocalContext.current
            cacheLabel = context.getString(R.string.tts_tab_cloud_cache)
            val device = remember { SharedMobileEpubTtsAdapter(context) }
            val cloud = remember {
                object : SharedMobileEpubCloudTts by AndroidSharedMobileEpubCloudTts(context) {
                    override fun cachedChapterVoices() = listOf("Voice A", "Voice B")
                    override fun cachedChapters(voiceId: String): List<io.github.fpqc.doxa.shared.ReaderTtsCacheChapter> {
                        requestedVoice = voiceId
                        return emptyList()
                    }
                }
            }
            DisposableEffect(Unit) { onDispose { device.release(); cloud.release() } }
            MaterialTheme {
                SharedMobileReaderTtsSettingsSheet(
                    tts = device, onDismiss = {}, cloudTts = cloud, cloudTtsVoiceId = "Voice A",
                )
            }
        }
        compose.onNodeWithText(cacheLabel).performClick()
        compose.runOnIdle { assertEquals("Voice A", requestedVoice) }
        compose.onNodeWithText("Voice A").performTouchInput { click() }
        compose.onNodeWithText("Voice B").performClick()
        compose.runOnIdle { assertEquals("Voice B", requestedVoice) }
    }
}

package io.github.fpqc.doxa.desktop

import io.github.fpqc.doxa.shared.GEMINI_CLOUD_TTS_MODEL_ID
import io.github.fpqc.doxa.shared.ReaderAiByokSettings
import io.github.fpqc.doxa.shared.SharedFeaturePolicy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopBuildProfileTest {
    @Test
    fun `standard desktop flavor offers online OSS features without paid services`() {
        val profile = desktopBuildProfileForFlavor("standard")

        assertEquals(DesktopFlavorStandard, profile.flavor)
        assertEquals(EpistemeDesktopStandardAppName, profile.appName)
        assertEquals("OSS edition", profile.buildLabel)
        assertEquals(SharedFeaturePolicy.OssOnline, profile.featurePolicy)
        assertTrue(profile.legalLinks.privacyPolicyUrl == "https://github.com/fpqc/doxa/blob/Doxa/docs/PRIVACY.md")
        assertTrue(profile.legalLinks.termsUrl.endsWith("/oss-terms-of-service.html"))
        assertTrue(profile.featurePolicy.networkAccess)
        assertTrue(profile.featurePolicy.byokAi)
        assertTrue(profile.byokAiAvailable)
        assertFalse(profile.aiKeySettingsAvailable)
        assertFalse(profile.creditBackedCloudTtsControlsAvailable)
    }

    @Test
    fun `oss offline desktop flavor disables network backed features`() {
        val profile = desktopBuildProfileForFlavor("oss-offline")

        assertEquals(DesktopFlavorOssOffline, profile.flavor)
        assertEquals(EpistemeDesktopOssAppName, profile.appName)
        assertEquals("Offline OSS edition", profile.buildLabel)
        assertEquals(SharedFeaturePolicy.OssOffline, profile.featurePolicy)
        assertTrue(profile.legalLinks.privacyPolicyUrl == "https://github.com/fpqc/doxa/blob/Doxa/docs/PRIVACY.md")
        assertTrue(profile.legalLinks.termsUrl.endsWith("/oss-terms-of-service.html"))
        assertFalse(profile.featurePolicy.networkAccess)
        assertFalse(profile.featurePolicy.aiAndCloud)
        assertTrue(profile.featurePolicy.byokAi)
        assertFalse(profile.byokAiAvailable)
        assertFalse(profile.aiKeySettingsAvailable)
        assertFalse(profile.featurePolicy.opdsCatalogs)
        assertFalse(profile.featurePolicy.googleFontsDownload)
        assertFalse(profile.creditBackedCloudTtsControlsAvailable)
    }

    @Test
    fun `oss desktop flavor aliases resolve to offline oss profile`() {
        val profile = desktopBuildProfileForFlavor("oss")

        assertEquals(DesktopFlavorOssOffline, profile.flavor)
        assertEquals(EpistemeDesktopOssAppName, profile.appName)
        assertEquals(SharedFeaturePolicy.OssOffline, profile.featurePolicy)
    }

    @Test
    fun `desktop BYOK settings are only exposed by an online OSS-style policy`() {
        val settings = ReaderAiByokSettings(
            geminiKey = "gemini_secret",
            modelForAll = "gemini:gemini-flash-lite-latest"
        )
        val onlineOssPolicy = SharedFeaturePolicy.OssOnline

        val onlineOssProfile = DesktopBuildProfile(
            flavor = "oss-online",
            appName = "Doxa oss",
            buildLabel = "OSS edition",
            featurePolicy = onlineOssPolicy
        )

        assertTrue(onlineOssProfile.byokAiAvailable)
        assertFalse(onlineOssProfile.aiKeySettingsAvailable)
        assertEquals(settings, settings.withDesktopFeaturePolicy(onlineOssPolicy))
        assertFalse(settings.withDesktopFeaturePolicy(SharedFeaturePolicy.Standard).hideReaderAiFeatures)
        assertFalse(settings.withDesktopFeaturePolicy(SharedFeaturePolicy.OssOffline).hideReaderAiFeatures)

        val byokCloudTtsSettings = settings.copy(
            geminiKey = "gemini_secret",
            ttsModel = GEMINI_CLOUD_TTS_MODEL_ID
        )
        val desktopByokSettings = byokCloudTtsSettings.withDesktopFeaturePolicy(onlineOssPolicy)
        assertEquals(GEMINI_CLOUD_TTS_MODEL_ID, desktopByokSettings.ttsModel)
        assertTrue(desktopByokSettings.isCloudTtsAvailable)
        assertFalse(
            DesktopBuildProfile(
                flavor = "oss-online",
                appName = "Doxa oss",
                buildLabel = "OSS edition",
                featurePolicy = onlineOssPolicy
            ).creditBackedCloudTtsControlsAvailable
        )
    }

    @Test
    fun `desktop tts worker requires its own configured endpoint`() {
        val config = DesktopCloudConfig(
            aiWorkerUrl = "https://example.com/ai",
            ttsWorkerUrl = "",
            firebaseWebApiKey = "",
            firebaseProjectId = "",
            googleOAuthClientId = "",
            googleOAuthClientSecret = ""
        )

        assertTrue(config.isAiWorkerConfigured)
        assertFalse(config.isTtsWorkerConfigured)
    }

    @Test
    fun `desktop cloud tts adapter allows byok before credit worker`() {
        val byokAdapter = DesktopGeminiCloudTtsAdapter(
            settingsProvider = {
                ReaderAiByokSettings(
                    geminiKey = "gemini_secret",
                    ttsModel = GEMINI_CLOUD_TTS_MODEL_ID
                )
            },
            networkAccess = { true },
            workerUrlProvider = { "" }
        )
        val workerAdapter = DesktopGeminiCloudTtsAdapter(
            settingsProvider = { ReaderAiByokSettings(serverBackedCloudTts = true) },
            networkAccess = { true },
            workerUrlProvider = { "https://example.com/tts" }
        )
        val unavailableAdapter = DesktopGeminiCloudTtsAdapter(
            settingsProvider = { ReaderAiByokSettings() },
            networkAccess = { true },
            workerUrlProvider = { "https://example.com/tts" }
        )

        assertTrue(byokAdapter.isAvailable)
        assertTrue(workerAdapter.isAvailable)
        assertFalse(unavailableAdapter.isAvailable)
    }

    @Test
    fun `desktop persisted AI settings keep Android model controls and force visibility`() {
        val settings = ReaderAiByokSettings(
            geminiKey = " gemini_secret ",
            groqKey = " groq_secret ",
            useOneModel = true,
            modelForAll = "groq:qwen/qwen3-32b",
            defineModel = "gemini:gemini-flash-lite-latest",
            summarizeModel = "groq:llama-3.3-70b-versatile",
            recapModel = "gemini:gemini-2.5-flash-lite",
            hideReaderAiFeatures = true
        )

        val persisted = settings.toDesktopPersistableAiSettings()

        assertEquals("gemini_secret", persisted.geminiKey)
        assertEquals("groq_secret", persisted.groqKey)
        assertTrue(persisted.useOneModel)
        assertEquals("groq:qwen/qwen3-32b", persisted.modelForAll)
        assertEquals("gemini:gemini-flash-lite-latest", persisted.defineModel)
        assertEquals("groq:llama-3.3-70b-versatile", persisted.summarizeModel)
        assertEquals("gemini:gemini-2.5-flash-lite", persisted.recapModel)
        assertFalse(persisted.hideReaderAiFeatures)
    }

    @Test
    fun `desktop diagnostics are disabled unless explicitly enabled`() {
        assertFalse(desktopDiagnosticsFlag(null))
        assertFalse(desktopDiagnosticsFlag(""))
        assertFalse(desktopDiagnosticsFlag("false"))
        assertFalse(desktopDiagnosticsFlag("1"))

        assertTrue(desktopDiagnosticsFlag("true"))
        assertTrue(desktopDiagnosticsFlag(" TRUE "))
    }

}

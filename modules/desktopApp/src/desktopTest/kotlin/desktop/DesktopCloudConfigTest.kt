package io.github.fpqc.doxa.desktop

import kotlin.test.Test
import kotlin.test.assertFalse

class DesktopCloudConfigTest {
    @Test
    fun desktopStartsWithoutUpstreamAccountOrWorkerConfiguration() {
        val config = loadDesktopCloudConfig()
        assertFalse(config.isAuthConfigured)
        assertFalse(config.isAiWorkerConfigured)
        assertFalse(config.isTtsWorkerConfigured)
    }
}

package io.github.fpqc.doxa

import io.github.fpqc.doxa.shared.SharedFeaturePolicy
import io.github.fpqc.doxa.shared.SharedSettingsHubInput
import io.github.fpqc.doxa.shared.SharedSettingsPlatform

fun androidSettingsHubInput(
    uiState: ReaderScreenState,
    isOfflineBuild: Boolean = BuildConfig.IS_OFFLINE,
    isDebugBuild: Boolean = BuildConfig.DEBUG,
    hideReaderAi: Boolean = false,
    fpsOverlayEnabled: Boolean = false,
    debugMarketingThemeEnabled: Boolean = false,
): SharedSettingsHubInput {
    val supportsAiKeys = !isOfflineBuild
    val featurePolicy = if (isOfflineBuild) {
        SharedFeaturePolicy.OssOffline
    } else {
        SharedFeaturePolicy.OssOnline
    }
    return SharedSettingsHubInput(
        platform = SharedSettingsPlatform.ANDROID,
        featurePolicy = featurePolicy,
        isDebugBuild = isDebugBuild,
        accountAvailable = false,
        syncAvailable = false,
        folderSyncAvailable = false,
        aiSettingsAvailable = supportsAiKeys,
        ttsSettingsAvailable = true,
        includePdfReaderDefaults = true,
        includeReaderToolbar = true,
        unifiedReaderSettings = true,
        includeLanguage = true,
        includeScreenCaptureProtection = true,
        includeExternalFileBehavior = true,
        includeCustomFonts = true,
        includeStrictFileFilter = true,
        includePdfFileNameDisplayName = true,
        includeHideReaderAi = !isOfflineBuild,
        supportProjectAvailable = true,
        isTabsEnabled = uiState.isTabsEnabled,
        useStrictFileFilter = uiState.useStrictFileFilter,
        usePdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
        isScreenCaptureProtectionEnabled = uiState.isScreenCaptureProtectionEnabled,
        hideReaderAi = hideReaderAi,
        includeFpsOverlayToggle = isDebugBuild,
        fpsOverlayEnabled = fpsOverlayEnabled,
        includeDebugMarketingThemeToggle = isDebugBuild,
        debugMarketingThemeEnabled = debugMarketingThemeEnabled,
    )
}

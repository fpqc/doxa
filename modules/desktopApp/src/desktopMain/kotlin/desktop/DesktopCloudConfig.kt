package io.github.fpqc.doxa.desktop

internal data class DesktopCloudConfig(
    val aiWorkerUrl: String,
    val ttsWorkerUrl: String,
    val firebaseWebApiKey: String,
    val firebaseProjectId: String,
    val googleOAuthClientId: String,
    val googleOAuthClientSecret: String
) {
    val isAuthConfigured: Boolean
        get() = firebaseWebApiKey.isNotBlank() &&
            firebaseProjectId.isNotBlank() &&
            googleOAuthClientId.isNotBlank()

    val isAiWorkerConfigured: Boolean get() = aiWorkerUrl.isNotBlank()
    val isTtsWorkerConfigured: Boolean get() = ttsWorkerUrl.isNotBlank()
}

internal fun loadDesktopCloudConfig() = DesktopCloudConfig(
    aiWorkerUrl = "",
    ttsWorkerUrl = "",
    firebaseWebApiKey = "",
    firebaseProjectId = "",
    googleOAuthClientId = "",
    googleOAuthClientSecret = ""
)

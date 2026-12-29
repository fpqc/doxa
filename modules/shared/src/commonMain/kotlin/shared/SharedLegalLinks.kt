package io.github.fpqc.doxa.shared

const val DOXA_PRIVACY_POLICY_URL = "https://github.com/fpqc/doxa/blob/Doxa/docs/PRIVACY.md"
const val EPISTEME_POLICY_BASE_URL = "https://aryan-raj3112.github.io/reader-policy"

enum class SharedLegalProfile {
    STANDARD,
    OSS
}

data class SharedLegalLinks(
    val privacyPolicyUrl: String,
    val termsUrl: String,
    val licensesUrl: String
)

fun sharedLegalLinksForProfile(profile: SharedLegalProfile): SharedLegalLinks {
    val termsPath = when (profile) {
        SharedLegalProfile.STANDARD -> "terms-and-conditions.html"
        SharedLegalProfile.OSS -> "oss-terms-of-service.html"
    }
    return SharedLegalLinks(
        privacyPolicyUrl = DOXA_PRIVACY_POLICY_URL,
        termsUrl = "$EPISTEME_POLICY_BASE_URL/$termsPath",
        licensesUrl = "$EPISTEME_POLICY_BASE_URL/licenses.html"
    )
}

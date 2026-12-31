package io.github.fpqc.doxa.shared

private const val DOCS = "https://github.com/fpqc/doxa/blob/Doxa/docs"

const val DOXA_LICENSE_ID = "AGPL-3.0-only"

enum class SharedLegalProfile {
    STANDARD,
    OSS
}

data class SharedLegalLinks(
    val privacyPolicyUrl: String,
    val termsUrl: String,
    val licensesUrl: String
)

val doxaLegalLinks = SharedLegalLinks(
    privacyPolicyUrl = "$DOCS/PRIVACY.md",
    termsUrl = "$DOCS/licensing/LICENSE",
    licensesUrl = "$DOCS/licensing/README.md",
)

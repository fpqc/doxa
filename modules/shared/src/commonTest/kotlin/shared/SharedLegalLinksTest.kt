package io.github.fpqc.doxa.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class SharedLegalLinksTest {
    @Test
    fun `all profiles link to Doxa privacy and retain their other legal pages`() {
        val standard = sharedLegalLinksForProfile(SharedLegalProfile.STANDARD)
        val oss = sharedLegalLinksForProfile(SharedLegalProfile.OSS)

        assertEquals("https://github.com/fpqc/doxa/blob/Doxa/docs/PRIVACY.md", standard.privacyPolicyUrl)
        assertEquals("$EPISTEME_POLICY_BASE_URL/terms-and-conditions.html", standard.termsUrl)
        assertEquals("https://github.com/fpqc/doxa/blob/Doxa/docs/PRIVACY.md", oss.privacyPolicyUrl)
        assertEquals("$EPISTEME_POLICY_BASE_URL/oss-terms-of-service.html", oss.termsUrl)
        assertEquals(standard.licensesUrl, oss.licensesUrl)
    }
}

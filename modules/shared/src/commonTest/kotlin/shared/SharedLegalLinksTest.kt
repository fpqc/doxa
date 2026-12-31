package io.github.fpqc.doxa.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class SharedLegalLinksTest {
    @Test
    fun `all platforms share Doxa legal links`() {
        val docs = "https://github.com/fpqc/doxa/blob/Doxa/docs"
        assertEquals("AGPL-3.0-only", DOXA_LICENSE_ID)
        assertEquals("$docs/PRIVACY.md", doxaLegalLinks.privacyPolicyUrl)
        assertEquals("$docs/licensing/LICENSE", doxaLegalLinks.termsUrl)
        assertEquals("$docs/licensing/README.md", doxaLegalLinks.licensesUrl)
    }
}

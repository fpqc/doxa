package io.github.fpqc.doxa

import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidLegalLinksTest {
    @Test
    fun `android oss flavor maps to oss legal pages`() {
        val links = legalLinksForAndroidFlavor("oss")
        org.junit.Assert.assertEquals(links, legalLinksForAndroidFlavor("libre"))

        assertTrue(links.privacyPolicyUrl == "https://github.com/fpqc/doxa/blob/Doxa/docs/PRIVACY.md")
        assertTrue(links.termsUrl.endsWith("/oss-terms-of-service.html"))
    }

    @Test
    fun `android pro flavor maps to standard legal pages`() {
        val links = legalLinksForAndroidFlavor("pro")

        assertTrue(links.privacyPolicyUrl == "https://github.com/fpqc/doxa/blob/Doxa/docs/PRIVACY.md")
        assertTrue(links.termsUrl.endsWith("/terms-and-conditions.html"))
    }
}

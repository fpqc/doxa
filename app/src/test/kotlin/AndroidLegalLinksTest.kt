package io.github.fpqc.doxa

import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidLegalLinksTest {
    @Test
    fun `drawer and About use Doxa privacy, app license and third-party notices`() {
        val docs = "https://github.com/fpqc/doxa/blob/Doxa/docs"
        assertEquals("$docs/PRIVACY.md", PRIVACY_POLICY_URL)
        assertEquals("$docs/licensing/LICENSE", TERMS_URL)
        assertEquals("$docs/licensing/README.md", LICENSES_URL)
    }
}

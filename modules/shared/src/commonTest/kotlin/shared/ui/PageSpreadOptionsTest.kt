package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.reader.ReaderPageSpreadMode.*
import kotlin.test.Test
import kotlin.test.assertEquals

class PageSpreadOptionsTest {
    @Test fun autoLeadsOnlyOnSurfacesThatOfferIt() {
        assertEquals(listOf(AUTO, SINGLE, TWO_PAGE), pageSpreadOptions(mapOf(AUTO to "Auto")))
        assertEquals(listOf(SINGLE, TWO_PAGE), pageSpreadOptions(emptyMap()))
    }
}

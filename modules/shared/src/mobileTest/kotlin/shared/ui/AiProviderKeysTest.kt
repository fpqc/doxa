package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.AiKeySaveError
import io.github.fpqc.doxa.shared.AiKeySaveResult
import io.github.fpqc.doxa.shared.ReaderFishVoice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class AiProviderKeysTest {
    @Test fun dismissalRetainsOnlyTheEditableValue() {
        val draft = AiKeyDraft()
        draft.value = "example"
        draft.request()
        draft.cancel()
        assertNull(draft.confirm("fish") { _, _ -> error("canceled") })
        assertEquals("example", draft.value)
    }

    @Test fun validationAndWriteFailureEachConsumeOneConfirmation() {
        val draft = AiKeyDraft()
        draft.value = "bad key"
        draft.request()
        assertEquals<AiKeySaveResult?>(AiKeySaveResult.Invalid(AiKeySaveError.MALFORMED),
            draft.confirm("fish") { _, _ -> error("invalid") })
        draft.value = "example"
        draft.request()
        val failure = AiKeySaveResult.Failed(AiKeySaveError.VERIFY_FAILED)
        assertEquals<AiKeySaveResult?>(failure, draft.confirm("fish") { provider, value ->
            assertEquals("fish", provider)
            assertEquals("example", value)
            failure
        })
        assertFalse(draft.confirming)
        assertEquals("", draft.value)
        assertNull(draft.confirm("fish") { _, _ -> error("duplicate") })
    }

    @Test fun sameVoicesUseTheCurrentLanguageLabels() {
        val voices = listOf(ReaderFishVoice("a", "b", "Voice", languages = listOf("ja", "", "ja", "en")))
        assertEquals(listOf("Favorites", "All", "en", "ja"), fishLanguageChoices(voices, "Favorites", "All"))
        assertEquals(listOf("Favoris", "Tout", "en", "ja"), fishLanguageChoices(voices, "Favoris", "Tout"))
    }
}

package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.ReaderTextureFilePrefix
import kotlin.test.Test
import kotlin.test.assertEquals

class ReaderTextureControlsTest {
    @Test fun importedTexturesKeepTheCurrentFileWithoutDuplicatingOrAddingBuiltIns() {
        val file = ReaderTextureFilePrefix + "linen.png"
        assertEquals(listOf(file), readerTextureChoices(emptyList(), file))
        assertEquals(listOf(file), readerTextureChoices(listOf(file, file), file))
        assertEquals(emptyList(), readerTextureChoices(emptyList(), "paper"))
    }
}

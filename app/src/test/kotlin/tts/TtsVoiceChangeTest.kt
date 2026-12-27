package io.github.fpqc.doxa.tts

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class TtsVoiceChangeTest {
    @Test fun voiceLanguageLabelsHandleVendorCodesAndPreserveRealLocales() {
        fun label(tag: String) = deviceVoiceDisplayLocale(Locale.forLanguageTag(tag), Locale.ENGLISH)
        assertEquals(Locale.US, label("usa"))
        assertEquals(Locale.CHINA, label("chn"))
        assertEquals(Locale.forLanguageTag("zh-Hant-TW"), label("zh-Hant-TW"))
        assertEquals(Locale.CANADA_FRENCH, label("fr-CA"))
        assertNull(label("qzz"))
        assertNull(label("und"))
        assertNull(deviceVoiceDisplayLocale(null, Locale.ENGLISH))
    }

    @Test fun sameLocaleCanOfferDifferentNarratorsAndConnections() {
        val voices = listOf("alice-local", "bob-local", "alice-network").map {
            deviceVoiceLabel("English", deviceVoiceVariant(it, emptySet()), if (it.endsWith("local")) "On device" else "Requires internet")
        }
        assertEquals(3, voices.distinct().size)
        assertEquals("alice · English · On device", voices.first())
    }

    @Test fun profileMetadataAndGoogleVariantCodesAreDistinctFromLanguage() {
        assertEquals("Read_aloud", deviceVoiceVariant("Read_aloud_123456", setOf("0", "123456")))
        assertEquals("custom_123456", deviceVoiceVariant("custom_123456", emptySet()))
        assertEquals("aua", deviceVoiceVariant("en-au-x-aua-network", emptySet()))
        assertEquals("aub", deviceVoiceVariant("en-au-x-aub-local", emptySet()))
    }

    @Test fun restartKeepsPositionAndPlaybackIntent() {
        fun pick(playing: Boolean = false, loadingPlay: Boolean = false, held: Boolean = false) =
            readerVoiceRestart("READER", false, 7, 10, playing, loadingPlay, held)
        assertEquals(ReaderVoiceRestart(7, false),
            readerVoiceRestart("AUDIOBOOK_TTS", false, 7, 10, false, false, false, listen = true))
        assertEquals(ReaderVoiceRestart(7, false), pick())
        assertEquals(ReaderVoiceRestart(7, true), pick(playing = true))
        assertEquals(ReaderVoiceRestart(7, true), pick(loadingPlay = true))
        assertEquals(ReaderVoiceRestart(7, false), pick(playing = true, held = true))
    }

    @Test fun unrelatedOrFinishedPlaybackIsLeftAlone() {
        for (source in listOf(null, "", "AUDIOBOOK_TTS"))
            assertNull(readerVoiceRestart(source, false, 1, 2, true, false, false))
        assertNull(readerVoiceRestart("READER", true, 1, 2, true, false, false))
        assertNull(readerVoiceRestart("READER", false, -1, 2, true, false, false))
    }
}

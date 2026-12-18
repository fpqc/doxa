package io.github.fpqc.doxa.epubreader

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.epub.stream.SourceText
import java.text.BreakIterator
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** Reports observed internal boundaries as UTF-16 offsets. Accuracy is scored
 * separately so platform-specific decisions are never pinned as expectations. */
class SentenceProbeTest {
    @Test fun keepRealEndingsAndRejectFalseOnes() {
        fun check(marked: String, keep: Boolean) {
            val offset = marked.indexOf('|')
            assertEquals(marked, keep, EnglishBoundaryVeto.keep(marked.replace("|", ""), offset))
        }
        for (marked in listOf(
            "See vol. |XIV for more.", "Try e.g. |Alice in Wonderland.",
            "“Halt!” |she called.", "“Who?” |asked Dr. Lee.",
            "I met Lieut. |Dan.", "St. |John arrived.", "Messrs. |Smith and Co.",
        )) check(marked, false)
        for (marked in listOf(
            "He called Dan. |She answered.", "It was May. |June was warmer.",
            "“Stop!” |She waved.", "It was over. |Then I left.", "“Yes!” |“Good.”",
            "We read vol. |The abbreviation is unusual.", "She met Dr. Fox. |He waved.",
        )) check(marked, true)
    }

    @Test fun measure() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val lines = runner.context.assets.open("sentence-probe.tsv").bufferedReader().use { it.readLines() }
        for (language in listOf("en", "en-US", "en-GB", "en-US-u-ss-standard")) {
            val iterator = BreakIterator.getSentenceInstance(Locale.forLanguageTag(language))
            val filtered = mutableListOf<String>()
            val report = lines.map { line ->
                val text = line.substringAfter('	').replace('|', ' ')
                val source = SourceText.build(0, language, sequenceOf(text))
                val offsets = source.sentences.drop(1).map { it.range.start.offset }
                iterator.setText(text)
                val direct = generateSequence { iterator.next().takeIf { it != BreakIterator.DONE } }
                    .filter { it < text.length }.toList()
                assertEquals(direct, offsets)
                filtered += offsets.filter { EnglishBoundaryVeto.keep(text, it) }.joinToString(",")
                offsets.joinToString(",")
            }
            runner.sendStatus(0, Bundle().apply {
                putString("filtered", language + "=" + filtered.joinToString(";") + "#")
                putString("probe", language + "=" + report.joinToString(";") + "#")
            })
        }
    }
}

package io.github.fpqc.doxa.epubreader

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.epub.stream.SourceText
import io.github.fpqc.heurisplit.Heurisplit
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
            assertEquals(marked, keep, Heurisplit("en").keep(marked.replace("|", ""), offset))
        }
        for (marked in listOf(
            "Cf. |Brown", "See pl. |IV.", "Act II, sc. |4.", "See col. |III.",
            "Wade v. |Jacobs", "See vol. |XIV for more.", "Try e.g. |Alice in Wonderland.",
            "“Halt!” |she called.", "“Who?” |asked Dr. Lee.",
            "I met Lieut. |Dan.", "St. |John arrived.", "Messrs. |Smith and Co.",
        )) check(marked, false)
        for (marked in listOf(
            "The date was Oct. |I stayed home.", "It ends with pl. |She went home.",
            "He called Dan. |She answered.", "It was May. |June was warmer.",
            "“Stop!” |She waved.", "It was over. |Then I left.", "“Yes!” |“Good.”",
            "We read vol. |The abbreviation is unusual.", "She met Dr. Fox. |He waved.",
        )) check(marked, true)
    }

    @Test fun languageFixturesThroughSourceIndex() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val failures = mutableListOf<String>()
        val languages = mutableSetOf<String>()
        assets.open("heurisplit.tsv").bufferedReader().useLines { lines ->
            lines.forEach { row ->
                val fields = row.split('\t')
                val tag = fields.first()
                languages += tag
                val expected = fields.drop(1)
                val source = SourceText.build(0, tag, sequenceOf(expected.joinToString(" ")))
                val actual = source.sentences.map { source.read(it.range) }
                if (actual != expected) failures += "$tag $expected vs $actual"
            }
        }
        assertEquals(18, languages.size)
        assertEquals(emptyList<String>(), failures)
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
                assertEquals(Heurisplit(language).starts(text).drop(1), offsets)
                filtered += offsets.joinToString(",")
                direct.joinToString(",")
            }
            runner.sendStatus(0, Bundle().apply {
                putString("filtered", language + "=" + filtered.joinToString(";") + "#")
                putString("probe", language + "=" + report.joinToString(";") + "#")
            })
        }
    }
}

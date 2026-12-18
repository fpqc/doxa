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
    @Test fun measure() {
        val runner = InstrumentationRegistry.getInstrumentation()
        val lines = runner.context.assets.open("sentence-probe.tsv").bufferedReader().use { it.readLines() }
        for (language in listOf("en", "en-US", "en-GB", "en-US-u-ss-standard")) {
            val iterator = BreakIterator.getSentenceInstance(Locale.forLanguageTag(language))
            val report = lines.map { line ->
                val text = line.substringAfter('	').replace('|', ' ')
                val source = SourceText.build(0, language, sequenceOf(text))
                val offsets = source.sentences.drop(1).map { it.range.start.offset }
                iterator.setText(text)
                val direct = generateSequence { iterator.next().takeIf { it != BreakIterator.DONE } }
                    .filter { it < text.length }.toList()
                assertEquals(direct, offsets)
                offsets.joinToString(",")
            }
            runner.sendStatus(0, Bundle().apply {
                putString("probe", language + "=" + report.joinToString(";") + "#")
            })
        }
    }
}

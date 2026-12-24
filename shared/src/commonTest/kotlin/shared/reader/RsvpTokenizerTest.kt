package io.github.fpqc.doxa.shared.reader

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RsvpTokenizerTest {

    private fun tokenize(
        text: String,
        originOffset: Int = 0,
        authoredOffset: Int? = null,
    ): List<RsvpWord> = tokenizeBlocks(
        spineIndex = 0,
        blocks = listOf(
            RsvpSourceBlock(
                blockIndex = 0,
                text = text,
                originOffset = originOffset,
                authoredOffset = authoredOffset,
            )
        ),
    )

    @Test
    fun orpTablePivotsOnTheExpectedLetter() {
        val expected = mapOf(
            "try" to "r",
            "let" to "e",
            "goal" to "o",
            "your" to "o",
            "rush" to "u",
            "word" to "o",
            "speed" to "e",
            "belief" to "l",
            "simple" to "m",
            "register" to "i",
        )
        for ((word, pivot) in expected) {
            val index = computeOrpIndex(word)
            assertEquals(pivot, word.substring(index, index + 1), "ORP for $word")
        }
        assertEquals(0, computeOrpIndex(""))
        assertEquals(1, computeOrpIndex("!!!"))
        assertEquals(3, computeOrpIndex("(speed)"))
        assertEquals(4, computeOrpIndex("(register)"))
        assertEquals(5, computeOrpIndex("abcdefghijklmnopqr"))
    }

    @Test
    fun rsvpWordSlicesAndClampsOrp() {
        val word = RsvpWord(
            text = "speed",
            orpIndex = computeOrpIndex("speed"),
            spineIndex = 0,
            blockIndex = 0,
            charOffset = 0,
            charEnd = 5,
        )
        assertEquals(2, word.safeOrpIndex)
        assertEquals("sp", word.prefix)
        assertEquals("e", word.pivot)
        assertEquals("ed", word.suffix)

        val outOfRange = word.copy(orpIndex = 99)
        assertEquals(4, outOfRange.safeOrpIndex)
        assertEquals("d", outOfRange.pivot)

        val empty = RsvpWord("", 4, 0, 0, 0, 0)
        assertEquals(0, empty.safeOrpIndex)
        assertEquals("", empty.prefix)
        assertEquals("", empty.pivot)
        assertEquals("", empty.suffix)
    }

    @Test
    fun tokenizesAndPreservesOffsetsAndFlags() {
        val words = tokenizeBlocks(
            spineIndex = 2,
            blocks = listOf(RsvpSourceBlock(blockIndex = 5, text = "Try let goal.", originOffset = 100)),
        )

        assertEquals(listOf("Try", "let", "goal."), words.map { it.text })
        assertEquals(listOf(2, 2, 2), words.map { it.spineIndex })
        assertEquals(listOf(5, 5, 5), words.map { it.blockIndex })
        assertEquals(listOf(100, 104, 108), words.map { it.charOffset })
        assertEquals(listOf(103, 107, 113), words.map { it.charEnd })
        assertEquals(listOf("r", "e", "o"), words.map { it.pivot })
        assertEquals(listOf(true, false, false), words.map { it.isSentenceStart })
        assertEquals(listOf(false, false, true), words.map { it.isSentenceEnd })
        assertEquals(listOf(false, false, true), words.map { it.isParagraphEnd })
    }

    @Test
    fun authoredOffsetsUseResolverThenBlockFallback() {
        val resolved = tokenizeBlocks(
            spineIndex = 0,
            blocks = listOf(RsvpSourceBlock(0, "alpha beta", originOffset = 50, authoredOffset = 200)),
        ) { _, charOffset ->
            if (charOffset == 50) 900 else null
        }
        assertEquals(900, resolved[0].authoredOffset)
        assertEquals(206, resolved[1].authoredOffset)

        val fromBlock = tokenize("alpha beta", authoredOffset = 500)
        assertEquals(listOf(500, 506), fromBlock.map { it.authoredOffset })

        val noAuthored = tokenize("alpha beta")
        assertEquals(listOf(null, null), noAuthored.map { it.authoredOffset })
    }

    @Test
    fun punctuationWrappingMarksSentenceBoundaries() {
        val words = tokenize("\"Stop!\" (Really?) Mr. Smith met A. Friend.")

        assertEquals(listOf("\"Stop!\"", "(Really?)", "Mr.", "Smith", "met", "A.", "Friend."), words.map { it.text })
        assertEquals(listOf(true, true, false, false, false, false, true), words.map { it.isSentenceEnd })
        assertEquals(listOf(true, true, true, false, false, false, false), words.map { it.isSentenceStart })
        assertTrue(words.last().isParagraphEnd)
    }

    @Test
    fun abbreviationsAndInitialsDoNotEndSentences() {
        val abbreviations = listOf(
            "mr.", "mrs.", "ms.", "dr.", "prof.", "sr.", "jr.", "st.", "vs.", "etc.", "e.g.", "i.e.",
        )
        for (abbreviation in abbreviations) {
            val words = tokenize("$abbreviation Next")
            assertFalse(words[0].isSentenceEnd, "abbreviation $abbreviation")
            assertFalse(words[1].isSentenceStart, "abbreviation $abbreviation")
            val upper = tokenize("${abbreviation.uppercase()} Next")
            assertFalse(upper[0].isSentenceEnd, "uppercase abbreviation $abbreviation")
        }

        val initials = tokenize("A. J. Friend")
        assertEquals(listOf(false, false, false), initials.map { it.isSentenceEnd })
        assertEquals(listOf(true, false, false), initials.map { it.isSentenceStart })
        assertFalse(tokenize("A.").single().isSentenceEnd)
    }

    @Test
    fun closingWrappersKeepTheSentenceEnd() {
        val closers = listOf("\"", "'", "”", "’", ")", "]", "}", "»", "」", "』", "》")
        for (closer in closers) {
            val words = tokenize("done.$closer Next")
            assertTrue(words[0].isSentenceEnd, "closer $closer")
            assertTrue(words[1].isSentenceStart, "closer $closer")
        }
        val terms = tokenize("Yes! No? Hmm… 是。 好！ 吗？")
        assertEquals(6, terms.size)
        assertTrue(terms.all { it.isSentenceEnd })
        assertTrue(terms.all { it.isSentenceStart })
    }

    @Test
    fun contractionsStayWholeAndDoNotEndSentences() {
        val words = tokenize("don't can't it's we've aren't")
        assertEquals(listOf("don't", "can't", "it's", "we've", "aren't"), words.map { it.text })
        assertTrue(words.none { it.isSentenceEnd })
        assertEquals(listOf(true, false, false, false, false), words.map { it.isSentenceStart })
    }

    @Test
    fun splitsDashesAndLongHyphenatedCompounds() {
        val dashed = tokenize("a—b en–dash")
        assertEquals(listOf("a—", "b", "en–", "dash"), dashed.map { it.text })
        assertEquals(listOf(0, 2, 4, 7), dashed.map { it.charOffset })
        assertEquals(listOf(2, 3, 7, 11), dashed.map { it.charEnd })

        assertEquals(listOf("state-of-the-art"), tokenize("state-of-the-art").map { it.text })

        val longCompound = "state-of-the-art-implementation"
        val split = tokenize(longCompound)
        assertEquals(
            listOf("state-", "of-", "the-", "art-", "implementation"),
            split.map { it.text },
        )
        assertEquals(longCompound, split.joinToString(separator = "") { it.text })

        val threshold = tokenize("counter-revolution")
        assertEquals(listOf("counter-", "revolution"), threshold.map { it.text })
    }

    @Test
    fun chunksSpacelessCjkRunsAndKeepsOffsets() {
        assertEquals(listOf("漢字"), tokenize("漢字").map { it.text })
        assertEquals(listOf("漢字仮"), tokenize("漢字仮").map { it.text })
        assertEquals(listOf("漢字", "仮名"), tokenize("漢字仮名").map { it.text })
        assertEquals(listOf("日本語", "文章"), tokenize("日本語文章").map { it.text })
        assertEquals(listOf("日本語", "文章漢"), tokenize("日本語文章漢").map { it.text })
        assertEquals(listOf("日本語", "文章", "漢字"), tokenize("日本語文章漢字").map { it.text })
        assertEquals(listOf("한국어", "문장"), tokenize("한국어문장").map { it.text })
        assertEquals(listOf("ひらが", "なカタ", "カナ"), tokenize("ひらがなカタカナ").map { it.text })
        assertEquals(listOf("abc", "漢字", "仮名"), tokenize("abc漢字仮名").map { it.text })

        assertEquals(listOf("日本語", "文章。"), tokenize("日本語文章。").map { it.text })
        assertEquals(listOf("「漢字", "仮名」"), tokenize("「漢字仮名」").map { it.text })

        val chunked = tokenize("漢字仮名", originOffset = 10)
        assertEquals(listOf(10, 12), chunked.map { it.charOffset })
        assertEquals(listOf(12, 14), chunked.map { it.charEnd })
    }

    @Test
    fun sentenceAndParagraphFlagsSpanBlocks() {
        val words = tokenizeBlocks(
            spineIndex = 1,
            blocks = listOf(
                RsvpSourceBlock(0, "   ", 0),
                RsvpSourceBlock(1, "One. Two", 0),
                RsvpSourceBlock(2, "Three Four.", 0),
            ),
        )
        assertEquals(listOf("One.", "Two", "Three", "Four."), words.map { it.text })
        assertEquals(listOf(1, 1, 2, 2), words.map { it.blockIndex })
        assertEquals(listOf(true, true, true, false), words.map { it.isSentenceStart })
        assertEquals(listOf(true, false, false, true), words.map { it.isSentenceEnd })
        assertEquals(listOf(false, true, false, true), words.map { it.isParagraphEnd })
        assertTrue(words.all { it.spineIndex == 1 })
        assertTrue(tokenizeBlocks(0, listOf(RsvpSourceBlock(0, " \n\t ", 0))).isEmpty())
    }

    @Test
    fun findStartWordIndexUsesBlockAndCharacterOffsets() {
        val words = tokenizeBlocks(
            spineIndex = 0,
            blocks = listOf(RsvpSourceBlock(3, "alpha beta gamma delta", originOffset = 100)),
        )
        assertEquals(0, findStartWordIndex(emptyList(), 3, 100))
        assertEquals(0, findStartWordIndex(words, 3, 100))
        assertEquals(1, findStartWordIndex(words, 3, 106))
        assertEquals(2, findStartWordIndex(words, 3, 110))
        assertEquals(0, findStartWordIndex(words, 2, 0))
        assertEquals(3, findStartWordIndex(words, 4, 0))
    }

    @Test
    fun findStartWordIndexPrefersAuthoredOffsetsAndFallsBack() {
        val words = tokenize("alpha beta gamma delta", originOffset = 100, authoredOffset = 1000)
        assertEquals(listOf(1000, 1006, 1011, 1017), words.map { it.authoredOffset })
        assertEquals(2, findStartWordIndex(words, 0, 0, targetAuthoredOffset = 1011))
        assertEquals(1, findStartWordIndex(words, 0, 0, targetAuthoredOffset = 1008))
        assertEquals(2, findStartWordIndex(words, 0, 0, targetAuthoredOffset = 1010))
        assertEquals(0, findStartWordIndex(words, 0, 0, targetAuthoredOffset = 50))
        assertEquals(3, findStartWordIndex(words, 0, 0, targetAuthoredOffset = 2000))

        val plain = tokenize("alpha beta gamma delta", originOffset = 100)
        assertEquals(1, findStartWordIndex(plain, 0, 106, targetAuthoredOffset = 500))
    }

    @Test
    fun sentenceNavigationCrossesBoundariesAsSignaled() {
        val words = tokenize("One two. Three four five. Six.")
        assertEquals(listOf(0, 2, 5), words.indices.filter { words[it].isSentenceStart })
        assertEquals(-1, previousSentenceStart(emptyList(), 0))
        assertEquals(0, nextSentenceStart(emptyList(), 0))

        assertEquals(-1, previousSentenceStart(words, 0))
        assertEquals(-1, previousSentenceStart(words, 1))
        assertEquals(0, previousSentenceStart(words, 3))
        assertEquals(2, previousSentenceStart(words, 4))
        assertEquals(2, previousSentenceStart(words, 5))
        assertEquals(-1, previousSentenceStart(words, -10))
        assertEquals(2, previousSentenceStart(words, 99))

        assertEquals(2, nextSentenceStart(words, 0))
        assertEquals(2, nextSentenceStart(words, 1))
        assertEquals(5, nextSentenceStart(words, 2))
        assertEquals(5, nextSentenceStart(words, 4))
        assertEquals(6, nextSentenceStart(words, 5))
        assertEquals(6, nextSentenceStart(words, 99))

        val single = tokenize("One two three.")
        assertEquals(-1, previousSentenceStart(single, 1))
        assertEquals(0, previousSentenceStart(single, 2))
        assertEquals(3, nextSentenceStart(single, 0))
    }
}

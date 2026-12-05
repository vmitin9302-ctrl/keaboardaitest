package io.keaboard.ai.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SwipeMatcherTest {

    private val lexicon = Lexicon.fromLines(
        listOf(
            "привет 1000",
            "приветствие 5",
            "пир 500",
            "пять 10",
            "пот 100",
        ),
    )

    @Test
    fun findsWordInNoisySequence() {
        // палец прошёл через п-п-р-и-и-и-в-в-е-е-т-т
        assertEquals("привет", SwipeMatcher.bestMatch("ппррииииввеетт", lexicon))
    }

    @Test
    fun ignoresSequenceWithWrongEnding() {
        assertNull(SwipeMatcher.bestMatch("привеи", lexicon))
    }

    @Test
    fun ignoresTooShortSequence() {
        assertNull(SwipeMatcher.bestMatch("пр", lexicon))
    }

    @Test
    fun acceptsUppercaseInput() {
        assertEquals("привет", SwipeMatcher.bestMatch("ППРРИИВВЕЕТТ", lexicon))
    }

    @Test
    fun picksMoreFrequentWordOfSameLength() {
        val words = Lexicon.fromLines(listOf("пот 100", "пят 1000"))
        assertEquals("пят", SwipeMatcher.bestMatch("ппяятт", words))
    }

    @Test
    fun returnsNullWhenDictionaryHasNoCandidate() {
        assertNull(SwipeMatcher.bestMatch("ффыывв", lexicon))
    }
}

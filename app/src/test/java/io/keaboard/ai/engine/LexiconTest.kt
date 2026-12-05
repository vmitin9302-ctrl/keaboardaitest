package io.keaboard.ai.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LexiconTest {

    private val lexicon = Lexicon.fromLines(
        listOf(
            "привет 100",
            "приветствие 10",
            "приветик 5",
            "дом 50",
        ),
    )

    @Test
    fun containsAndFrequency() {
        assertTrue(lexicon.contains("дом"))
        assertEquals(50, lexicon.frequency("дом"))
        assertFalse(lexicon.contains("домище"))
        assertEquals(0, lexicon.frequency("домище"))
    }

    @Test
    fun prefixResultsAreOrderedByFrequency() {
        assertEquals(4, lexicon.size)
        assertEquals(
            listOf("привет", "приветствие", "приветик"),
            lexicon.withPrefix("привет", 3),
        )
    }

    @Test
    fun prefixRespectsLimit() {
        assertEquals(listOf("привет"), lexicon.withPrefix("привет", 1))
    }

    @Test
    fun unknownPrefixReturnsEmpty() {
        assertTrue(lexicon.withPrefix("кошка", 3).isEmpty())
    }

    @Test
    fun linesAreLowercasedAndDeduplicated() {
        val parsed = Lexicon.fromLines(listOf("Дом 10", "дом 20", "битый-формат"))
        assertEquals(1, parsed.size)
        assertEquals(20, parsed.frequency("дом"))
    }

    @Test
    fun candidatesAroundCoverNeighbouringLengths() {
        val lengths = lexicon.candidatesAround(6).map { lexicon.wordAt(it).length }.toSet()
        assertTrue(lengths.all { it in 5..7 })
    }
}

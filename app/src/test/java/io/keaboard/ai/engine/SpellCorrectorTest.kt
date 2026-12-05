package io.keaboard.ai.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpellCorrectorTest {

    private val lexicon = Lexicon.fromLines(
        listOf(
            "привет 1000",
            "приветствие 10",
            "дом 500",
            "дол 100",
            "стол 300",
            "столик 50",
            "пока 400",
        ),
    )
    private val corrector = SpellCorrector(lexicon)

    @Test
    fun fixesSingleSubstitution() {
        assertEquals("привет", corrector.correct("превет"))
    }

    @Test
    fun fixesAdjacentTransposition() {
        assertEquals("дом", corrector.correct("дмо"))
    }

    @Test
    fun keepsKnownWord() {
        assertNull(corrector.correct("привет"))
    }

    @Test
    fun ignoresShortWords() {
        assertNull(corrector.correct("да"))
    }

    @Test
    fun ignoresAllCapsWords() {
        assertNull(corrector.correct("ПРИВЕТТ"))
    }

    @Test
    fun preservesLeadingCapital() {
        assertEquals("Привет", corrector.correct("Превет"))
    }

    @Test
    fun suggestsByPrefixOrderedByFrequency() {
        assertEquals(listOf("дом", "дол"), corrector.suggestions("до", 2))
    }

    @Test
    fun emptyPrefixHasNoSuggestions() {
        assertEquals(emptyList<String>(), corrector.suggestions("", 3))
    }
}

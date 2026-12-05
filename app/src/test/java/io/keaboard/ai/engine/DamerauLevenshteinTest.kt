package io.keaboard.ai.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DamerauLevenshteinTest {

    @Test
    fun identicalStringsHaveZeroDistance() {
        assertEquals(0, DamerauLevenshtein.distance("слово", "слово"))
    }

    @Test
    fun substitutionCostsOne() {
        assertEquals(1, DamerauLevenshtein.distance("кот", "кит"))
    }

    @Test
    fun adjacentTranspositionCostsOne() {
        assertEquals(1, DamerauLevenshtein.distance("тке", "тек"))
    }

    @Test
    fun insertionAndDeletionCostOneEach() {
        assertEquals(1, DamerauLevenshtein.distance("дом", "дома"))
        assertEquals(2, DamerauLevenshtein.distance("дом", "домик"))
    }

    @Test
    fun limitStopsEarlyAndReportsBeyondLimit() {
        val distance = DamerauLevenshtein.distance("кот", "собака", 2)
        assertTrue(distance > 2)
    }

    @Test
    fun emptyStrings() {
        assertEquals(3, DamerauLevenshtein.distance("", "три"))
        assertEquals(3, DamerauLevenshtein.distance("три", ""))
    }
}

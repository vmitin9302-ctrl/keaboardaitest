package io.keaboard.ai.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceCaseTest {

    @Test
    fun emptyFieldStartsWithCapital() {
        assertTrue(SentenceCase.shouldCapitalize(""))
        assertTrue(SentenceCase.shouldCapitalize("   "))
    }

    @Test
    fun capitalAfterSentenceEnd() {
        assertTrue(SentenceCase.shouldCapitalize("Привет."))
        assertTrue(SentenceCase.shouldCapitalize("Как дела? "))
        assertTrue(SentenceCase.shouldCapitalize("Ура!"))
    }

    @Test
    fun noCapitalInMiddleOfWord() {
        assertFalse(SentenceCase.shouldCapitalize("привет"))
        assertFalse(SentenceCase.shouldCapitalize("привет, как"))
    }

    @Test
    fun doubleSpaceBecomesSentence() {
        assertEquals(". ", SentenceCase.doubleSpaceReplacement("привет  "))
        assertEquals(". ", SentenceCase.doubleSpaceReplacement("42  "))
    }

    @Test
    fun doubleSpaceIgnoredWithoutWord() {
        assertNull(SentenceCase.doubleSpaceReplacement("  "))
        assertNull(SentenceCase.doubleSpaceReplacement("привет "))
        assertNull(SentenceCase.doubleSpaceReplacement("ну,  "))
    }
}

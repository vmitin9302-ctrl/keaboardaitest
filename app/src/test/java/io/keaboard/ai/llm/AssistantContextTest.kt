package io.keaboard.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantContextTest {

    @Test
    fun selectionWinsOverFieldAndClipboard() {
        val context = AssistantSource.capture(
            selected = "выделенный",
            before = "текст поля",
            clipboard = "буфер",
            limit = 100,
        )
        assertTrue(context.fromSelection)
        assertFalse(context.fromClipboard)
        assertEquals("выделенный", context.text)
        assertEquals("", context.rawBeforeCursor)
    }

    @Test
    fun fieldTextKeepsRawSpacesButTrimsPromptText() {
        val raw = "  Привет, мир!\n  "
        val context = AssistantSource.capture(
            selected = null,
            before = raw,
            clipboard = "буфер",
            limit = 100,
        )
        assertFalse(context.fromSelection)
        assertFalse(context.fromClipboard)
        assertEquals("Привет, мир!", context.text)
        assertEquals(raw, context.rawBeforeCursor)
    }

    @Test
    fun trailingSpacesInRawAreNotLost() {
        val raw = "строка   "
        val context = AssistantSource.capture(null, raw, "clipboard", 100)
        assertEquals("строка", context.text)
        assertEquals("строка   ", context.rawBeforeCursor)
        assertEquals(raw.length, context.rawBeforeCursor.length)
    }

    @Test
    fun clipboardIsUsedOnlyForEmptyField() {
        val context = AssistantSource.capture(null, "", "  из буфера  ", 100)
        assertTrue(context.fromClipboard)
        assertEquals("  из буфера  ", context.text)
        assertEquals("", context.rawBeforeCursor)
    }

    @Test
    fun emptyEverythingProducesEmptyContext() {
        val context = AssistantSource.capture(null, null, null, 100)
        assertEquals("", context.text)
        assertEquals("", context.rawBeforeCursor)
        assertFalse(context.fromSelection)
        assertFalse(context.fromClipboard)
    }

    @Test
    fun limitAppliesToPromptText() {
        val context = AssistantSource.capture(null, "abcdefghij", null, 4)
        assertEquals("abcd", context.text)
        assertEquals("abcdefghij", context.rawBeforeCursor)
    }

    @Test
    fun replacementKeepsLeadingIndentOnce() {
        assertEquals("  результат", AssistantInsertPolicy.withIndent("  исходник", "результат"))
        assertEquals("  результат", AssistantInsertPolicy.withIndent("  исходник", "  результат"))
        assertEquals("результат", AssistantInsertPolicy.withIndent("без отступа", "результат"))
    }

    @Test
    fun replaceOnlyWhenThereIsSomethingToReplace() {
        assertTrue(
            AssistantInsertPolicy.canReplace(
                AssistantContext("текст", "текст", fromSelection = false, fromClipboard = false),
            ),
        )
        assertFalse(
            AssistantInsertPolicy.canReplace(
                AssistantContext("буфер", "", fromSelection = false, fromClipboard = true),
            ),
        )
    }
}
